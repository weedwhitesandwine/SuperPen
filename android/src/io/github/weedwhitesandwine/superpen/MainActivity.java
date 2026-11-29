package io.github.weedwhitesandwine.superpen;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppQosSettings;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * SuperPen: turns a Supernote (or any Android 9+ tablet with a pen) into a Bluetooth pen
 * tablet for a computer. The app registers as a Bluetooth HID digitizer and sends the pen's
 * position, pressure, eraser and side button. Nothing is drawn on the tablet itself.
 */
public class MainActivity extends Activity {
    static final String TAG = "SuperPen";

    // HID report descriptor: one pen, report ID 1. Five bits (tip, barrel, eraser, invert,
    // in range) + 3 padding bits, X and Y (0-32767, physical size in 0.1 mm filled in at
    // runtime so the computer knows the real shape), pressure (0-4095), tilt X/Y (degrees).
    static byte[] descriptor(int widthTenthMm, int heightTenthMm) {
        int[] d = {
            0x05, 0x0D, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x01, 0x09, 0x20, 0xA1, 0x00,
            0x09, 0x42, 0x09, 0x44, 0x09, 0x45, 0x09, 0x3C, 0x09, 0x32,
            0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x05, 0x81, 0x02,
            0x75, 0x03, 0x95, 0x01, 0x81, 0x03,
            0x05, 0x01, 0x75, 0x10, 0x95, 0x01, 0x15, 0x00, 0x26, 0xFF, 0x7F,
            0x55, 0x0E, 0x65, 0x11, 0x35, 0x00,
            0x09, 0x30, 0x46, widthTenthMm & 0xFF, (widthTenthMm >> 8) & 0xFF, 0x81, 0x02,
            0x09, 0x31, 0x46, heightTenthMm & 0xFF, (heightTenthMm >> 8) & 0xFF, 0x81, 0x02,
            0x05, 0x0D, 0x65, 0x00, 0x55, 0x00, 0x45, 0x00,
            0x09, 0x30, 0x26, 0xFF, 0x0F, 0x81, 0x02,
            0x09, 0x3D, 0x09, 0x3E, 0x15, 0xA6, 0x25, 0x5A, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
            0xC0, 0xC0
        };
        byte[] b = new byte[d.length];
        for (int i = 0; i < d.length; i++) b[i] = (byte) d[i];
        return b;
    }

    PadView pad;
    BluetoothHidDevice hid;
    volatile BluetoothDevice host;
    String status = "starting…";
    boolean registered;

    // Tell the user as soon as a computer has paired, before it connects.
    final BroadcastReceiver bondReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (d == null || host != null) return;
            if (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0) == BluetoothDevice.BOND_BONDED) {
                visibleUntil = 0;
                setStatus("paired with " + d.getName() + ": connecting…");
            }
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        loadSettings();
        pad = new PadView(this);
        setContentView(pad);
        registerReceiver(bondReceiver, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
        startSender();
        startBluetooth();
    }

    // Android drops a HID app whenever it leaves the screen, so register again on return.
    @Override
    protected void onResume() {
        super.onResume();
        if (hid != null && !registered) register();
    }

    String baseStatus = "starting…";

    void setStatus(String s) {
        baseStatus = s;
        if (host == null && SystemClock.uptimeMillis() < visibleUntil)
            s = "visible for 2 minutes: run superpen pair on the computer";
        status = s;
        Log.i(TAG, s);
        pad.invalidate();
    }

    void startBluetooth() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) { setStatus("this tablet has no Bluetooth"); return; }
        if (!a.isEnabled()) { setStatus("Bluetooth is off: turn it on and reopen"); return; }
        boolean ok = a.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                hid = (BluetoothHidDevice) proxy;
                register();
            }
            public void onServiceDisconnected(int profile) {
                hid = null; host = null;
                setStatus("Bluetooth stopped");
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) setStatus("this tablet can't act as a Bluetooth pen");
        else pad.postDelayed(() -> {
            if (hid == null) setStatus("this tablet can't act as a Bluetooth pen");
        }, 5000);
    }

    void register() {
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int wTenth = Math.round(m.widthPixels / m.xdpi * 254);
        int hTenth = Math.round(m.heightPixels / m.ydpi * 254);
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
            "SuperPen", "Pen tablet", "SuperPen",
            BluetoothHidDevice.SUBCLASS2_DIGITIZER_TABLET, descriptor(wTenth, hTenth));
        BluetoothHidDeviceAppQosSettings qos = new BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_GUARANTEED, 800, 9, 0, 11250, 11250);
        boolean ok = hid.registerApp(sdp, null, qos, getMainExecutor(), new BluetoothHidDevice.Callback() {
            @Override public void onAppStatusChanged(BluetoothDevice plugged, boolean isRegistered) {
                registered = isRegistered;
                if (!isRegistered) { setStatus("paused"); return; }
                // Reconnect to the computer used last time. The first connection is made from
                // the computer (superpen pair, then superpen).
                String last = prefs().getString("host", null);
                if (last == null) { setStatus("not paired yet: tap Pair, then run superpen pair on the computer"); return; }
                try {
                    hid.connect(BluetoothAdapter.getDefaultAdapter().getRemoteDevice(last));
                    setStatus("connecting…");
                } catch (Exception e) {
                    setStatus("waiting: run superpen on the computer");
                }
            }
            @Override public void onConnectionStateChanged(BluetoothDevice d, int state) {
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    host = d;
                    prefs().edit().putString("host", d.getAddress()).apply();
                    setStatus("connected to " + d.getName());
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    if (d.equals(host)) host = null;
                    setStatus("not connected: run superpen on the computer");
                } else if (state == BluetoothProfile.STATE_CONNECTING) {
                    setStatus("connecting to " + d.getName() + "…");
                }
            }
            @Override public void onGetReport(BluetoothDevice d, byte type, byte id, int size) {
                hid.replyReport(d, type, id, new byte[9]);
            }
        });
        if (!ok) setStatus("this tablet refused to act as a Bluetooth pen");
    }

    // Pair: make the tablet visible for two minutes so `superpen pair` can find it. Supernote's
    // own Bluetooth page does not make the tablet visible.
    static final int VISIBLE_S = 120;
    long visibleUntil;

    void makeVisible() {
        Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, VISIBLE_S);
        try {
            startActivity(i);
            visibleUntil = SystemClock.uptimeMillis() + VISIBLE_S * 1000L;
            pad.postDelayed(() -> setStatus(baseStatus), VISIBLE_S * 1000L + 500);
        } catch (Exception e) {
            setStatus("couldn't make the tablet visible");
        }
    }

    // Close: hang up and shut the app. (Supernote's home button only covers the app, which
    // would otherwise stay connected.)
    void closeApp() {
        try { if (hid != null && host != null) hid.disconnect(host); } catch (Exception ignored) {}
        finishAndRemoveTask();
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(bondReceiver); } catch (Exception ignored) {}
        if (sender != null) sender.interrupt();
        if (hid != null) {
            try { hid.unregisterApp(); } catch (Exception ignored) {}
            BluetoothAdapter.getDefaultAdapter().closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        }
        super.onDestroy();
    }

    // ---- Sending ----
    // Reports go out on their own thread: the newest position wins, at most one report every
    // SEND_MS, and changes of tip/button/proximity are never dropped. The screen thread never
    // waits for Bluetooth (sending ~500 points/s from it froze the app).
    static final int SEND_MS = 8;
    final Object lock = new Object();
    final ArrayDeque<byte[]> mustSend = new ArrayDeque<>();
    byte[] latest;
    int lastBits = -1;
    Thread sender;

    void startSender() {
        sender = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                byte[] r;
                synchronized (lock) {
                    while (mustSend.isEmpty() && latest == null) {
                        try { lock.wait(); } catch (InterruptedException e) { return; }
                    }
                    r = !mustSend.isEmpty() ? mustSend.poll() : latest;
                    if (r == latest) latest = null;
                }
                BluetoothDevice h = host;
                BluetoothHidDevice d = hid;
                if (h != null && d != null) d.sendReport(h, 1, r);
                try { Thread.sleep(SEND_MS); } catch (InterruptedException e) { return; }
            }
        }, "pen-sender");
        sender.start();
    }

    // ---- Settings ----
    // Pen area as fractions of the screen. turn: 0 upright, 1 sideways with the tablet's top
    // edge on the right, 2 sideways with it on the left. side: 0 right-click, 1 eraser, 2 off.
    float aL = 0, aT = 0, aR = 1, aB = 1;
    int turn = 0, side = 1;
    String ratio = "Full";
    boolean wasInside;

    SharedPreferences prefs() { return getSharedPreferences("superpen", MODE_PRIVATE); }

    void loadSettings() {
        SharedPreferences p = prefs();
        aL = p.getFloat("aL", 0); aT = p.getFloat("aT", 0); aR = p.getFloat("aR", 1); aB = p.getFloat("aB", 1);
        turn = p.getInt("turn", 0); side = p.getInt("side", 1); ratio = p.getString("ratio", "Full");
    }

    void saveSettings() {
        prefs().edit().putFloat("aL", aL).putFloat("aT", aT).putFloat("aR", aR).putFloat("aB", aB)
            .putInt("turn", turn).putInt("side", side).putString("ratio", ratio).apply();
    }

    void send(MotionEvent e, boolean hover, boolean leaving, float w, float h) {
        if (host == null) return;
        int tool = e.getToolType(0);
        if (tool != MotionEvent.TOOL_TYPE_STYLUS && tool != MotionEvent.TOOL_TYPE_ERASER) return;  // ignore fingers
        float u = (e.getX() / w - aL) / (aR - aL), v = (e.getY() / h - aT) / (aB - aT);
        boolean inside = u >= 0 && u <= 1 && v >= 0 && v <= 1;
        if (!inside && !wasInside) return;
        wasInside = inside && !leaving;
        if (!inside) leaving = true;                   // left the area: pen goes out of range
        float X, Y;
        if (turn == 1) { X = 1 - v; Y = u; } else if (turn == 2) { X = v; Y = 1 - u; } else { X = u; Y = v; }
        boolean eraser = tool == MotionEvent.TOOL_TYPE_ERASER;
        int act = e.getActionMasked();
        boolean down = !hover && !leaving && act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL;
        boolean barrel = (e.getButtonState() & (MotionEvent.BUTTON_STYLUS_PRIMARY | MotionEvent.BUTTON_SECONDARY)) != 0;
        if (barrel && side == 1) { eraser = true; barrel = false; }   // hold the side button to erase
        else if (side == 2) barrel = false;
        int bits = (down ? 1 : 0) | (barrel ? 2 : 0) | (eraser && down ? 4 : 0) | (eraser ? 8 : 0) | (leaving ? 0 : 16);
        int x = clamp(Math.round(X * 32767), 0, 32767);
        int y = clamp(Math.round(Y * 32767), 0, 32767);
        int p = down ? clamp(Math.round(e.getPressure() / 0.9f * 4095), 1, 4095) : 0;
        byte[] r = { (byte) bits, (byte) x, (byte) (x >> 8), (byte) y, (byte) (y >> 8),
                     (byte) p, (byte) (p >> 8), 0, 0 };
        synchronized (lock) {
            if (bits != lastBits) { mustSend.add(r); lastBits = bits; latest = null; }
            else latest = r;
            lock.notify();
        }
    }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    static final String[] RATIOS = { "Full", "16:10", "16:9", "4:3", "3:2", "Custom" };
    static final String[] TURNS = { "Upright", "Top on right", "Top on left" };
    static final String[] SIDES = { "Right-click", "Eraser", "Off" };

    class PadView extends View {
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint();
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF settingsBtn = new RectF(24, 24, 234, 104);
        final RectF closeBtn = new RectF(254, 24, 464, 104);
        final RectF pairBtn = new RectF(484, 24, 694, 104);
        final List<Object[]> buttons = new ArrayList<>();   // {RectF, action}
        boolean editing, startedOnButton;
        // editor working copy, in screen pixels
        float eL, eT, eR, eB;
        int eTurn, eSide;
        String eRatio;
        int dragCorner = -1;
        boolean dragMove;
        float grabX, grabY;
        long lastDraw;

        PadView(Context c) {
            super(c);
            setBackgroundColor(Color.WHITE);
            line.setColor(Color.BLACK);
            line.setStyle(Paint.Style.STROKE);
            text.setColor(Color.BLACK);
            text.setTextSize(38);
        }

        // ---------- pen mode ----------
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (editing) return editTouch(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                requestUnbufferedDispatch(e);
                startedOnButton = settingsBtn.contains(e.getX(), e.getY()) || closeBtn.contains(e.getX(), e.getY()) || pairBtn.contains(e.getX(), e.getY());
            }
            if (startedOnButton) {
                if (a == MotionEvent.ACTION_UP && settingsBtn.contains(e.getX(), e.getY())) openEditor();
                if (a == MotionEvent.ACTION_UP && closeBtn.contains(e.getX(), e.getY())) closeApp();
                if (a == MotionEvent.ACTION_UP && pairBtn.contains(e.getX(), e.getY())) makeVisible();
                return true;
            }
            if (a == MotionEvent.ACTION_DOWN) { touching = true; removeCallbacks(penAway); }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) touching = false;
            send(e, false, false, getWidth(), getHeight());
            return true;
        }

        // Android says "stopped hovering" just before every touch-down. Passing that on as
        // "pen left" made some programs (Pinta) drop the stroke, so the pen only counts as gone
        // if no touch follows within PEN_AWAY_MS. Hover reports while touching are ignored.
        static final int PEN_AWAY_MS = 120;
        boolean touching;
        MotionEvent lastHover;
        final Runnable penAway = () -> {
            if (!touching && lastHover != null) send(lastHover, true, true, getWidth(), getHeight());
        };

        @Override
        public boolean onGenericMotionEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (!editing && (a == MotionEvent.ACTION_HOVER_MOVE || a == MotionEvent.ACTION_HOVER_ENTER || a == MotionEvent.ACTION_HOVER_EXIT)) {
                if (touching) return true;
                if (a == MotionEvent.ACTION_HOVER_EXIT) {
                    if (lastHover != null) lastHover.recycle();
                    lastHover = MotionEvent.obtain(e);
                    removeCallbacks(penAway);
                    postDelayed(penAway, PEN_AWAY_MS);
                } else {
                    removeCallbacks(penAway);
                    send(e, true, false, getWidth(), getHeight());
                }
                return true;
            }
            return super.onGenericMotionEvent(e);
        }

        // ---------- settings screen ----------
        void openEditor() {
            int W = getWidth(), H = getHeight();
            eL = aL * W; eT = aT * H; eR = aR * W; eB = aB * H;
            eTurn = turn; eRatio = ratio; eSide = side;
            editing = true;
            invalidate();
        }

        // Width/height of the box on the tablet for a screen shape (as the user sees it) and turn.
        float boxAspect(String r, int t) {
            float R;
            switch (r) {
                case "16:10": R = 16f / 10; break;
                case "16:9": R = 16f / 9; break;
                case "4:3": R = 4f / 3; break;
                case "3:2": R = 3f / 2; break;
                default: return -1;
            }
            return t == 0 ? R : 1 / R;
        }

        void applyRatio(String r) {
            eRatio = r;
            int W = getWidth(), H = getHeight();
            if (r.equals("Full")) { eL = 0; eT = 0; eR = W; eB = H; return; }
            float k = boxAspect(r, eTurn);
            if (k < 0) return;                          // Custom: keep the box as it is
            float w = W, h = W / k;
            if (h > H) { h = H; w = H * k; }
            eL = (W - w) / 2; eR = eL + w; eT = (H - h) / 2; eB = eT + h;
        }

        // The tablet is shown as a small picture between the controls; the box is edited there.
        RectF preview() {
            int W = getWidth(), H = getHeight();
            float top = 560, bottom = H - 180, availW = W - 160, availH = bottom - top;
            float k = Math.min(availW / W, availH / H);
            float pw = W * k, ph = H * k, l = (W - pw) / 2, t = top + (availH - ph) / 2;
            return new RectF(l, t, l + pw, t + ph);
        }

        boolean editTouch(MotionEvent e) {
            RectF P = preview();
            float ps = P.width() / getWidth();
            float sx = e.getX(), sy = e.getY();
            float x = (sx - P.left) / ps, y = (sy - P.top) / ps;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                for (Object[] b : buttons) if (((RectF) b[0]).contains(sx, sy)) { press((String) b[1]); return true; }
                float[][] c = { {eL, eT}, {eR, eT}, {eL, eB}, {eR, eB} };
                dragCorner = -1; dragMove = false;
                for (int i = 0; i < 4; i++) if (Math.abs(x - c[i][0]) * ps < 60 && Math.abs(y - c[i][1]) * ps < 60) dragCorner = i;
                if (dragCorner < 0 && x > eL && x < eR && y > eT && y < eB) { dragMove = true; grabX = x; grabY = y; }
                return true;
            }
            if (a == MotionEvent.ACTION_MOVE && (dragCorner >= 0 || dragMove)) {
                int W = getWidth(), H = getHeight();
                if (dragMove) {
                    float dx = Math.max(-eL, Math.min(W - eR, x - grabX));
                    float dy = Math.max(-eT, Math.min(H - eB, y - grabY));
                    eL += dx; eR += dx; eT += dy; eB += dy; grabX += dx; grabY += dy;
                } else {
                    // the opposite corner stays put
                    float ax = (dragCorner == 0 || dragCorner == 2) ? eR : eL;
                    float ay = (dragCorner == 0 || dragCorner == 1) ? eB : eT;
                    x = Math.max(0, Math.min(W, x)); y = Math.max(0, Math.min(H, y));
                    float w = Math.max(120, Math.abs(x - ax)), h = Math.max(120, Math.abs(y - ay));
                    if (eRatio.equals("Full")) eRatio = "Custom";
                    float k = boxAspect(eRatio, eTurn);
                    if (k > 0) { if (w / h > k) w = h * k; else h = w / k; }
                    float dirX = x < ax ? -1 : 1, dirY = y < ay ? -1 : 1;
                    if (ax + dirX * w < 0 || ax + dirX * w > W) { w = dirX < 0 ? ax : W - ax; if (k > 0) h = w / k; }
                    if (ay + dirY * h < 0 || ay + dirY * h > H) { h = dirY < 0 ? ay : H - ay; if (k > 0) w = h * k; }
                    float nx = ax + dirX * w, ny = ay + dirY * h;
                    eL = Math.min(ax, nx); eR = Math.max(ax, nx); eT = Math.min(ay, ny); eB = Math.max(ay, ny);
                    dragCorner = (nx < ax ? 0 : 1) + (ny < ay ? 0 : 2);
                }
                long now = SystemClock.uptimeMillis();
                if (now - lastDraw > 120) { lastDraw = now; invalidate(); }   // gentle on e-ink
                return true;
            }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { dragCorner = -1; dragMove = false; invalidate(); }
            return true;
        }

        void press(String act) {
            if (act.startsWith("ratio:")) applyRatio(act.substring(6));
            else if (act.startsWith("side:")) eSide = Integer.parseInt(act.substring(5));
            else if (act.startsWith("turn:")) { eTurn = Integer.parseInt(act.substring(5)); applyRatio(eRatio); }
            else if (act.equals("save")) {
                int W = getWidth(), H = getHeight();
                aL = eL / W; aT = eT / H; aR = eR / W; aB = eB / H;
                turn = eTurn; ratio = eRatio; side = eSide;
                saveSettings();
                editing = false;
            } else if (act.equals("cancel")) editing = false;
            invalidate();
        }

        void button(Canvas c, RectF r, String label, boolean on, String act) {
            fill.setColor(on ? Color.BLACK : Color.WHITE);
            c.drawRect(r, fill);
            line.setStrokeWidth(3);
            c.drawRect(r, line);
            text.setColor(on ? Color.WHITE : Color.BLACK);
            c.drawText(label, r.centerX() - text.measureText(label) / 2, r.centerY() + 13, text);
            text.setColor(Color.BLACK);
            if (act != null) buttons.add(new Object[] { r, act });
        }

        @Override
        protected void onDraw(Canvas c) {
            int W = getWidth(), H = getHeight();
            buttons.clear();
            if (!editing) {
                // dashed outline of the pen area, two buttons and one status line
                line.setStrokeWidth(3);
                line.setPathEffect(new DashPathEffect(new float[] { 18, 14 }, 0));
                c.drawRect(aL * W + 2, aT * H + 2, aR * W - 2, aB * H - 2, line);
                line.setPathEffect(null);
                button(c, settingsBtn, "Settings", false, null);
                button(c, closeBtn, "Close", false, null);
                button(c, pairBtn, "Pair", false, null);
                c.drawText(status, 24, 160, text);
                return;
            }
            RectF P = preview();
            float k = P.width() / W;
            line.setStrokeWidth(4);
            c.drawRoundRect(P.left - 14, P.top - 14, P.right + 14, P.bottom + 14, 22, 22, line);
            float bl = P.left + eL * k, bt = P.top + eT * k, br = P.left + eR * k, bb = P.top + eB * k;
            line.setStrokeWidth(5);
            c.drawRect(bl, bt, br, bb, line);
            fill.setColor(Color.BLACK);
            float[][] cs = { {bl, bt}, {br, bt}, {bl, bb}, {br, bb} };
            for (float[] p : cs) c.drawRect(p[0] - 20, p[1] - 20, p[0] + 20, p[1] + 20, fill);
            c.drawText("Pen area: drag a corner to resize, drag inside to move", 40, 70, text);
            float bw = (W - 80 - 5 * 16) / 6f;
            for (int i = 0; i < RATIOS.length; i++) {
                float x0 = 40 + i * (bw + 16);
                button(c, new RectF(x0, 200, x0 + bw, 290), RATIOS[i], RATIOS[i].equals(eRatio), "ratio:" + RATIOS[i]);
            }
            float tw = (W - 80 - 2 * 16) / 3f;
            for (int i = 0; i < TURNS.length; i++) {
                float x0 = 40 + i * (tw + 16);
                button(c, new RectF(x0, 310, x0 + tw, 400), TURNS[i], i == eTurn, "turn:" + i);
            }
            c.drawText("Side button:", 40, 478, text);
            float lw = text.measureText("Side button:") + 30, sw = (W - 80 - lw - 2 * 16) / 3f;
            for (int i = 0; i < SIDES.length; i++) {
                float x0 = 40 + lw + i * (sw + 16);
                button(c, new RectF(x0, 420, x0 + sw, 510), SIDES[i], i == eSide, "side:" + i);
            }
            float half = (W - 80 - 16) / 2f;
            button(c, new RectF(40, H - 140, 40 + half, H - 50), "Cancel", false, "cancel");
            button(c, new RectF(56 + half, H - 140, W - 40, H - 50), "Save", true, "save");
        }
    }
}
