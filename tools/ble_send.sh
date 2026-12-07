#!/bin/bash
# usage: ble_send.sh MAC "33 01 00" ["aa 05 01" ...]
# Connects with bluetoothctl, enables notify on 2b10+2b11, writes each packet (padded + XOR) without response.
# Full session log goes to ./ble.log; grep it for "Value" to see any notifications. Close the Govee app first.
MAC=$1; shift
pkt(){ python3 -I -c 'import sys
b=[int(x,16) for x in sys.argv[1].split()]; b+= [0]*(19-len(b)); c=0
for x in b: c^=x
print(" ".join("0x%02x"%x for x in b+[c]))' "$1"; }
{
  echo "scan on"; sleep 8; echo "scan off"; sleep 1
  echo "connect $MAC"; sleep 8
  echo "menu gatt"; sleep 0.5
  echo "select-attribute 00010203-0405-0607-0809-0a0b0c0d2b10"; sleep 0.5
  echo "notify on"; sleep 1
  echo "select-attribute 00010203-0405-0607-0809-0a0b0c0d2b11"; sleep 0.5; echo "notify on"; sleep 1
  for q in "$@"; do echo "write \"$(pkt "$q")\" 0 command"; sleep 2; done
  echo "back"; echo "disconnect $MAC"; sleep 2; echo quit
} | bluetoothctl 2>&1 | sed 's/\x1b\[[0-9;]*m//g' > ble.log 2>&1
