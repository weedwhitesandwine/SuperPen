#!/usr/bin/env python3
"""Make one Bluetooth link fast enough for a pen. Run as root (superpen calls it via pkexec).

Linux, as the side that started the connection, only polls the tablet about every 25 ms, so
the pen arrives in ~35 jumps a second. This asks the Bluetooth chip to poll that one link every
2.5 ms (HCI QoS Setup) and not to let it doze (link policy without sniff mode). Both settings
last only as long as the connection.

Usage: fastlink.py HANDLE        (HANDLE = the link's connection handle, a number)
"""
import socket
import struct
import sys
import time

if len(sys.argv) != 2 or not sys.argv[1].isdigit() or not 0 < int(sys.argv[1]) < 0x0F00:
    sys.exit("usage: fastlink.py HANDLE")
HANDLE = int(sys.argv[1])

s = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_RAW, socket.BTPROTO_HCI)
s.bind((0,))
# receive HCI events only
s.setsockopt(socket.SOL_HCI, socket.HCI_FILTER, struct.pack("<IIIHxx", 1 << 4, 0xFFFFFFFF, 0xFFFFFFFF, 0))
s.settimeout(1)


def command(ogf, ocf, params, finished_event=None):
    """Send an HCI command; return its status byte (0 = success) or None on timeout."""
    op = (ogf << 10) | ocf
    s.send(struct.pack("<BHB", 1, op, len(params)) + params)
    end = time.time() + 3
    while time.time() < end:
        try:
            pkt = s.recv(260)
        except socket.timeout:
            continue
        event = pkt[1]
        if finished_event is not None and event == finished_event:
            return pkt[3]
        if event == 0x0E and struct.unpack("<H", pkt[4:6])[0] == op:            # command complete
            return pkt[6]
        if event == 0x0F and struct.unpack("<H", pkt[5:7])[0] == op and pkt[3]:  # command refused
            return pkt[3]
    return None


policy = command(0x02, 0x000D, struct.pack("<HH", HANDLE, 0x0001))        # role switch only, no sniff
qos = command(0x02, 0x0007, struct.pack("<HBBIIII", HANDLE, 0, 2, 2000, 2000, 2500, 0xFFFFFFFF),
              finished_event=0x0D)                                         # guaranteed, 2.5 ms
ok = policy == 0 and qos == 0
print("ok" if ok else "failed (link policy status %s, QoS status %s)" % (policy, qos))
sys.exit(0 if ok else 1)
