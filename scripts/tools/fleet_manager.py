#!/usr/bin/env python3
"""
fleet_manager.py — EnPULSE Multi-Device Orchestrator

Manages multiple Android phones and watches simultaneously via ADB over WiFi.
Supports batch status monitoring, data pulling, APK installation, and report generation.

Usage:
  python scripts/tools/fleet_manager.py setup
  python scripts/tools/fleet_manager.py status
  python scripts/tools/fleet_manager.py reset     # start of run, after unplugging
  python scripts/tools/fleet_manager.py pull
  python scripts/tools/fleet_manager.py install
"""

from __future__ import annotations

import os
import sys
import json
import argparse
import subprocess
import concurrent.futures
import re
from datetime import datetime

import enpulse_stats

CONFIG_FILE = os.path.join(os.path.dirname(__file__), "fleet_config.json")
BENCHMARK_PACKAGE = "kaist.iclab.benchmark"

# Port scan range for ADB wireless debugging fallback (Android uses 37000-44000 typically)
ADB_PORT_SCAN_START = 37000
ADB_PORT_SCAN_END   = 47000
ADB_PORT_SCAN_WORKERS = 50   # concurrent scan threads

# --- Configuration & Utilities ---

def load_config() -> dict:
    """
    Loads the fleet configuration from fleet_config.json.
    
    Returns:
        dict: A dictionary containing the 'devices' list. Returns an empty structure if the file does not exist.
    """
    if not os.path.exists(CONFIG_FILE):
        return {"devices": []}
    with open(CONFIG_FILE, "r") as f:
        return json.load(f)

def save_config(data: dict):
    """
    Saves the fleet configuration to fleet_config.json.
    
    Args:
        data (dict): The configuration dictionary to save, typically containing a 'devices' list.
    """
    with open(CONFIG_FILE, "w") as f:
        json.dump(data, f, indent=2)

def run_adb(args: list, timeout: int = 15) -> tuple:
    """
    Executes an ADB command as a subprocess.
    
    Args:
        args (list): The list of arguments to pass to ADB (e.g., ["connect", "192.168.0.1:5555"]).
        timeout (int, optional): The maximum time to wait for the command to complete, in seconds. Pass None for no timeout.
        
    Returns:
        tuple: (success (bool), stdout (str), stderr (str))
    """
    try:
        cmd = ["adb"] + args
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        return res.returncode == 0, res.stdout.strip(), res.stderr.strip()
    except subprocess.TimeoutExpired:
        return False, "", "Timeout"
    except FileNotFoundError:
        print("❌ ADB not found. Please install Android Platform Tools.")
        sys.exit(1)

def select_target_devices(devices: list) -> list:
    """
    Prompts the user to filter the list of devices by type or by manual selection.
    Automatically probes and saves the device type if it is unknown.
    
    Args:
        devices (list): A list of device dictionaries from the configuration.
        
    Returns:
        list: A filtered list of device dictionaries based on user selection.
    """
    print("\n🎯 Select Target Devices:")
    print("1. All devices")
    print("2. Phones only")
    print("3. Watches only")
    print("4. Select specific devices (comma-separated)")
    
    choice = input("Select an option (1-4) [1]: ").strip() or "1"
    
    if choice == "1":
        return devices
        
    if choice in ["2", "3"]:
        target_type = "Watch" if choice == "3" else "Phone"
        filtered = [d for d in devices if d.get("type") == target_type]
        return filtered
        
    if choice == "4":
        print("\nAvailable devices:")
        for i, d in enumerate(devices):
            dtype = d.get("type", "Unknown")
            print(f"{i+1}. {d['name']} ({d['address']}) - {dtype}")
        sel = input("Enter device numbers (e.g., 1,3,4): ").strip()
        try:
            indices = [int(x.strip()) - 1 for x in sel.split(",") if x.strip()]
            return [devices[i] for i in indices if 0 <= i < len(devices)]
        except ValueError:
            print("❌ Invalid input.")
            return []
            
    return devices

# --- Core Device Operations ---

def check_device_status(device: dict) -> tuple:
    """
    Probes a single device for its battery level, benchmark service status, and local data folder count.
    
    Args:
        device (dict): The device dictionary containing 'name' and 'address'.
        
    Returns:
        tuple: (name, address, state, battery, benchmark_status, folder_count)
    """
    address = device["address"]
    name = device["name"]
    
    # 1. Connect if not connected
    run_adb(["connect", address], timeout=5)
    
    # 2. Check battery
    bat_success, bat_out, _ = run_adb(["-s", address, "shell", "dumpsys", "battery"], timeout=5)
    if not bat_success:
        return name, address, "Offline", "-", "-", "-"

    battery = "-"
    for line in bat_out.splitlines():
        if "level:" in line:
            battery = line.split(":")[1].strip() + "%"
            break

    # 3. Check Benchmark Service status
    srv_success, srv_out, _ = run_adb(["-s", address, "shell", "dumpsys", "activity", "services", BENCHMARK_PACKAGE], timeout=5)
    
    if "kaist.iclab.benchmark" in srv_out and "ServiceRecord{" in srv_out:
        status = "● Running"
        
        # Try getting elapsed time from 'ps' (Supported on Android 11+ Toybox)
        ps_success, ps_out, _ = run_adb(["-s", address, "shell", "ps", "-o", "NAME,ETIME"], timeout=5)
        found_time = False
        if ps_success:
            for line in ps_out.splitlines():
                if "kaist.iclab.benchmark" in line:
                    parts = line.strip().split()
                    if len(parts) >= 2 and ":" in parts[-1]:
                        status = f"● Running ({parts[-1]})"
                        found_time = True
                        break
                        
        # Fallback to dumpsys createTime if ps didn't work
        if not found_time:
            import re
            match = re.search(r"createTime=-?([0-9]+[a-zA-Z0-9]*)", srv_out)
            if match:
                status = f"● Running ({match.group(1)})"
    else:
        status = "■ Stopped"

    # 4. Count folders in EnPULSE (Phone) and Benchmarks (Watch)
    ls_success, ls_out, _ = run_adb(["-s", address, "shell", "ls", "-d", "/sdcard/Download/EnPULSE/*"], timeout=5)
    folders = [f for f in ls_out.splitlines() if "No such file" not in f and f.strip() and ("phone-" in f or "watch-" in f or "Benchmark" in f)]
    
    ls_watch_success, ls_watch_out, _ = run_adb(["-s", address, "shell", "ls", "-d", "/sdcard/Android/data/kaist.iclab.benchmark/files/Benchmarks/*", "/sdcard/Android/data/kaist.iclab.benchmark.wearable/files/Benchmarks/*"], timeout=5)
    watch_folders = [f for f in ls_watch_out.splitlines() if "No such file" not in f and f.strip() and ("watch-" in f or "Benchmark" in f)]
    
    # EnPULSE's built-in recorder on the watch (pradipta/testing builds); phone runs are in
    # Download/EnPULSE and already counted above
    ls_app_success, ls_app_out, _ = run_adb(["-s", address, "shell", "ls", "-d", enpulse_stats.WATCH_BENCHMARK_DIR + "/*"], timeout=5)
    app_folders = [f for f in ls_app_out.splitlines() if "No such file" not in f and ("phone-" in f or "watch-" in f)]

    folder_count = (len(folders) if ls_success and folders else 0) + (len(watch_folders) if ls_watch_success and watch_folders else 0) + (len(app_folders) if ls_app_success else 0)

    return name, address, "Online", battery, status, str(folder_count)

def is_device_connected(device: dict) -> bool:
    """
    Checks if a device is reachable and online via ADB.
    
    Args:
        device (dict): The device dictionary containing 'name' and 'address'.
        
    Returns:
        bool: True if device state is 'device' (connected and responsive), False otherwise.
    """
    address = device["address"]
    run_adb(["connect", address], timeout=4)
    success, state, _ = run_adb(["-s", address, "get-state"], timeout=4)
    return success and state.strip() == "device"

def pull_device_data(device: dict) -> tuple:
    """
    Extracts all benchmark data folders from a single device (Phone or Watch paths) to the local machine.
    
    Args:
        device (dict): The device dictionary containing 'name' and 'address'.
        
    Returns:
        tuple: (name, success_bool, status_message)
    """
    address = device["address"]
    name = device["name"]
    device_type = device.get("type", "Phone")
    
    # Ensure connected
    run_adb(["connect", address], timeout=5)
    
    local_path = os.path.expanduser(os.path.join("~", "Desktop", "EnPULSE-Data", name))
    os.makedirs(local_path, exist_ok=True)
    
    # Determine candidate remote paths based on device type
    if device_type == "Watch":
        candidate_paths = [
            "/sdcard/Android/data/kaist.iclab.benchmark/files/Benchmarks/.",
            "/sdcard/Android/data/kaist.iclab.benchmark.wearable/files/Benchmarks/.",
            "/sdcard/Download/EnPULSE/.",
        ]
    else:
        candidate_paths = [
            "/sdcard/Download/EnPULSE/.",
            "/sdcard/Android/data/kaist.iclab.benchmark/files/Benchmarks/.",
        ]
    
    pulled_any = False
    errors = []
    
    for rpath in candidate_paths:
        dir_check = rpath.rstrip("/.")
        chk_success, chk_out, _ = run_adb(["-s", address, "shell", "ls", "-d", f"{dir_check}/*"], timeout=5)
        if chk_success and chk_out.strip() and "No such file" not in chk_out:
            success, out, err = run_adb(["-s", address, "pull", rpath, local_path], timeout=300)
            if success:
                pulled_any = True
            elif err:
                errors.append(err.strip())
                
    # EnPULSE's own energy, CPU, memory and storage since the last reset
    stats_dir = os.path.join(local_path, "enpulse_stats", datetime.now().strftime("%Y-%m-%d_%H-%M-%S"))
    stats = enpulse_stats.collect(address, stats_dir)
    if not stats.get("error"):
        pulled_any = True
    else:
        errors.append(stats["error"])

    if pulled_any:
        return name, True, local_path + "\n" + enpulse_stats.format_summary(stats)
    
    if not errors:
        return name, False, "No benchmark data found on device"
    else:
        return name, False, " | ".join(errors)



# --- Auto-Discovery ---

def _get_mdns_port_for_ip(ip: str) -> str | None:
    """
    Queries 'adb mdns services' and looks for a _adb-tls-connect._tcp entry
    whose resolved address matches the given IP. Returns the port as a string,
    or None if not found.

    Android 11+ advertises its wireless debugging connection port via mDNS
    as '_adb-tls-connect._tcp'. The port changes every time the device
    reboots or wireless debugging is toggled, but the IP stays stable on
    a fixed-IP / DHCP-reserved network.
    """
    try:
        res = subprocess.run(
            ["adb", "mdns", "services"],
            capture_output=True, text=True, timeout=8
        )
        output = res.stdout + res.stderr
    except (subprocess.TimeoutExpired, FileNotFoundError):
        return None

    # Each line looks like:
    #   adb-<serial>  _adb-tls-connect._tcp.  <ip>:<port>
    # or (older adb format):
    #   <name>  _adb-tls-connect._tcp  <ip>  <port>
    for line in output.splitlines():
        if "_adb-tls-connect" not in line:
            continue
        # Try to find ip:port pattern
        match = re.search(r'(\d+\.\d+\.\d+\.\d+):(\d+)', line)
        if match and match.group(1) == ip:
            return match.group(2)
        # Fallback: ip and port are space-separated
        match2 = re.search(r'(\d+\.\d+\.\d+\.\d+)\s+(\d+)', line)
        if match2 and match2.group(1) == ip:
            return match2.group(2)
    return None


def _scan_port_for_ip(ip: str) -> str | None:
    """
    Fallback: scans the ADB_PORT_SCAN_START..ADB_PORT_SCAN_END range for
    the given IP and returns the first port on which 'adb connect' succeeds.
    This is slow (~seconds) but works even when mDNS is unavailable.
    """
    import socket

    def probe(port):
        try:
            with socket.create_connection((ip, port), timeout=0.3):
                return port
        except Exception:
            return None

    with concurrent.futures.ThreadPoolExecutor(max_workers=ADB_PORT_SCAN_WORKERS) as ex:
        futs = {ex.submit(probe, p): p for p in range(ADB_PORT_SCAN_START, ADB_PORT_SCAN_END + 1)}
        for fut in concurrent.futures.as_completed(futs):
            result = fut.result()
            if result is not None:
                # Verify it's actually an ADB port
                port_str = str(result)
                ok, out, _ = run_adb(["connect", f"{ip}:{port_str}"], timeout=5)
                if ok or "connected" in out.lower():
                    # Cancel remaining
                    for f in futs:
                        f.cancel()
                    return port_str
    return None


def rediscover_device(device: dict) -> tuple:
    """
    Tries to find the current ADB connection port for a known device.

    Strategy:
      1. Try mDNS (adb mdns services) — fast, zero config.
      2. If mDNS fails, fall back to a TCP port scan of the known IP.

    Args:
        device (dict): Device entry from fleet_config.json. Must have 'address'
                       (and optionally 'ip' for the bare IP).

    Returns:
        tuple: (name, old_address, new_address | None, method | error_msg)
    """
    name = device["name"]
    old_address = device["address"]

    # Extract bare IP — prefer explicit 'ip' field, fall back to parsing address
    ip = device.get("ip") or old_address.split(":")[0]

    # 1. Try mDNS first (fast)
    port = _get_mdns_port_for_ip(ip)
    if port:
        new_address = f"{ip}:{port}"
        return name, old_address, new_address, "mDNS"

    # 2. Fall back to TCP port scan
    port = _scan_port_for_ip(ip)
    if port:
        new_address = f"{ip}:{port}"
        return name, old_address, new_address, "port scan"

    return name, old_address, None, "Not found (device offline or mDNS unavailable)"


def cmd_rediscover():
    """
    Auto-discovers the current ADB connection ports for all known devices.

    When Android devices restart, their wireless debugging port changes.
    This command uses mDNS (adb mdns services) to find the new port for
    each known IP in fleet_config.json and updates it automatically.
    Falls back to a TCP port scan if mDNS is not available.
    """
    config = load_config()
    devices = config.get("devices", [])
    if not devices:
        print("❌ No devices in fleet. Run 'fleet_manager.py setup' first.")
        return

    print("=" * 60)
    print(" 🔍 Auto-Rediscovery — Scanning for new ADB ports")
    print("=" * 60)
    print("This will try mDNS first, then fall back to port scanning.")
    print("Ensure all devices have Wireless Debugging enabled.\n")

    # Ask which devices to target
    target_devices = select_target_devices(devices)
    if not target_devices:
        print("❌ No devices selected.")
        return

    print(f"\n⏳ Discovering ports for {len(target_devices)} device(s)...")

    results = []
    updated = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=min(len(target_devices), 8)) as executor:
        futs = {executor.submit(rediscover_device, d): d for d in target_devices}
        for fut in concurrent.futures.as_completed(futs):
            results.append(fut.result())

    results.sort(key=lambda x: x[0])

    print()
    for name, old_addr, new_addr, method in results:
        if new_addr is None:
            print(f"  ⚠️  {name}: {method}  (kept {old_addr})")
        elif new_addr == old_addr:
            print(f"  ✅ {name}: Port unchanged — {new_addr}  [{method}]")
        else:
            print(f"  ✅ {name}: {old_addr}  →  {new_addr}  [{method}]")
            # Update in config
            for d in config["devices"]:
                if d["name"] == name:
                    d["address"] = new_addr
                    break
            updated += 1

    if updated > 0:
        save_config(config)
        print(f"\n💾 Updated {updated} device(s) in fleet_config.json.")
    else:
        print("\nℹ️  No changes made.")

    # Optionally try connecting to updated devices
    print("\n⚡ Connecting to all discovered devices via ADB...")
    for name, old_addr, new_addr, method in results:
        addr = new_addr or old_addr
        ok, out, err = run_adb(["connect", addr], timeout=6)
        status = "✅" if (ok or "connected" in out.lower()) else "❌"
        print(f"  {status} {name} ({addr}): {out or err}")


# --- CLI Commands ---

def cmd_setup():
    """
    Interactive wizard to pair and connect new Android 11+ devices using Wireless Debugging.
    Saves paired devices to fleet_config.json.
    """
    print("=" * 60)
    print(" 📡 Fleet Setup - Wireless Debugging (Android 11+)")
    print("=" * 60)
    print("Ensure PC and all phones are on the same WiFi network.")
    print("On each phone:")
    print("  1. Go to Developer Options > Wireless Debugging")
    print("  2. Turn it ON")
    print("  3. Tap 'Pair device with pairing code'")
    print("-" * 60)

    config = load_config()
    devices = config.get("devices", [])

    while True:
        name = input("\nEnter device name (e.g. Phone-1) or 'q' to quit: ").strip()
        if name.lower() == 'q':
            break
        if not name:
            continue

        pair_ip_port = input(f"Enter Pairing IP address and port for {name} (e.g. 192.168.1.50:43211): ").strip()
        if not pair_ip_port:
            continue
            
        code = input("Enter 6-digit Wi-Fi pairing code: ").strip()
        
        print(f"⏳ Pairing with {pair_ip_port}...")
        success, out, err = run_adb(["pair", pair_ip_port, code])
        if success or "Successfully paired" in out:
            print("✅ Successfully paired!")
        else:
            print(f"❌ Pairing failed: {out} {err}")
            print("Please try again.")
            continue

        conn_addr = input("Enter IP address and port for Connection (shown on main Wireless Debugging screen, e.g. 192.168.1.50:39882): ").strip()
        print(f"⏳ Connecting to {conn_addr}...")
        c_success, c_out, c_err = run_adb(["connect", conn_addr])
        
        if "connected" in c_out.lower():
            print(f"✅ Successfully connected to {name}!")
            
            # Remove old entry if exists
            devices = [d for d in devices if d["name"] != name]
        
            # Determine device type and save
            success, out, _ = run_adb(["-s", conn_addr, "shell", "getprop", "ro.build.characteristics"], timeout=5)
            device_type = "Watch" if (success and "watch" in out.lower()) else "Phone"
            
            # Extract bare IP for future rediscovery
            bare_ip = conn_addr.split(":")[0]
            devices.append({
                "name": name,
                "ip": bare_ip,
                "address": conn_addr,
                "type": device_type
            })
            config["devices"] = devices
            save_config(config)
            print(f"💾 Saved {name} ({device_type}) @ {conn_addr} to fleet configuration.")
        else:
            print(f"❌ Connection failed: {c_out} {c_err}")

    print("\n✅ Setup complete. Current fleet:")
    for d in config["devices"]:
        print(f"  - {d['name']} ({d['address']})")

def cmd_status():
    """
    Queries all targeted devices in parallel to fetch their battery and benchmark service status.
    Prints the result in a formatted table.
    """
    config = load_config()
    devices = config.get("devices", [])
    if not devices:
        print("❌ No devices in fleet. Run 'fleet_manager.py setup' first.")
        return

    target_devices = select_target_devices(devices)
    if not target_devices:
        print("❌ No devices selected.")
        return

    print(f"\n📡 Querying status for {len(target_devices)} selected device(s)...")
    
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(target_devices)) as executor:
        futures = {executor.submit(check_device_status, d): d for d in target_devices}
        for future in concurrent.futures.as_completed(futures):
            results.append(future.result())

    # Sort by name
    results.sort(key=lambda x: x[0])

    print("\n╔" + "═"*12 + "╤" + "═"*22 + "╤" + "═"*9 + "╤" + "═"*11 + "╤" + "═"*19 + "╤" + "═"*11 + "╗")
    print(f"║ {'Device':<10} │ {'Address':<20} │ {'State':<7} │ {'Battery':<9} │ {'Benchmark':<17} │ {'Folders':<9} ║")
    print("╠" + "═"*12 + "╪" + "═"*22 + "╪" + "═"*9 + "╪" + "═"*11 + "╪" + "═"*19 + "╪" + "═"*11 + "╣")
    
    for name, addr, state, bat, bench, f_count in results:
        print(f"║ {name:<10} │ {addr:<20} │ {state:<7} │ {bat:<9} │ {bench:<17} │ {f_count:<9} ║")
        
    print("╚" + "═"*12 + "╧" + "═"*22 + "╧" + "═"*9 + "╧" + "═"*11 + "╧" + "═"*19 + "╧" + "═"*11 + "╝")

def cmd_pull():
    """
    Pulls benchmark data folders from all targeted connected devices in parallel.
    Saves the data into ~/Desktop/EnPULSE-Data.
    """
    config = load_config()
    devices = config.get("devices", [])
    if not devices:
        print("❌ No devices in fleet.")
        return

    target_devices = select_target_devices(devices)
    if not target_devices:
        print("❌ No devices selected.")
        return

    print(f"\n🔍 Checking ADB connectivity for {len(target_devices)} selected device(s)...")
    connected_devices = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(target_devices)) as executor:
        futures = {executor.submit(is_device_connected, d): d for d in target_devices}
        for future in concurrent.futures.as_completed(futures):
            dev = futures[future]
            if future.result():
                connected_devices.append(dev)

    connected_devices = [d for d in target_devices if d in connected_devices]

    if not connected_devices:
        print("❌ No connected devices found on ADB.")
        return

    print(f"\n📥 Pulling all benchmark data from {len(connected_devices)} connected device(s)...")
    
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(connected_devices)) as executor:
        futures = {executor.submit(pull_device_data, d): d for d in connected_devices}
        for future in concurrent.futures.as_completed(futures):
            results.append(future.result())

    results.sort(key=lambda x: x[0])
    for name, success, msg in results:
        if success:
            print(f"  ✅ {name}: Pulled all folders to {msg}")
        else:
            print(f"  ❌ {name}: Failed - {msg}")

def reset_device_stats(device: dict) -> tuple:
    """Clears batterystats and procstats on one device. Returns (name, ok, message)."""
    run_adb(["connect", device["address"]], timeout=5)
    results = enpulse_stats.reset(device["address"])
    ok = all(step_ok for _, step_ok, _ in results)
    message = ", ".join(f"{step} {'cleared' if step_ok else 'FAILED: ' + (msg or 'no output')}"
                        for step, step_ok, msg in results)
    return device["name"], ok, message

def cmd_reset():
    """
    Start of a run: clears batterystats and procstats on the selected devices, so the
    EnPULSE stats collected by 'pull' cover this run only. Unplug the devices first;
    batterystats does not count time spent charging.
    """
    config = load_config()
    devices = config.get("devices", [])
    if not devices:
        print("❌ No devices in fleet.")
        return

    target_devices = select_target_devices(devices)
    if not target_devices:
        print("❌ No devices selected.")
        return

    print("\n⚠️  Make sure the selected devices are unplugged before resetting.")
    print(f"🔄 Resetting EnPULSE stats on {len(target_devices)} device(s)...")
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(target_devices)) as executor:
        futures = {executor.submit(reset_device_stats, d): d for d in target_devices}
        for future in concurrent.futures.as_completed(futures):
            results.append(future.result())

    results.sort(key=lambda x: x[0])
    for name, ok, msg in results:
        print(f"  {'✅' if ok else '⚠️'} {name}: {msg}")

def cmd_install():
    """
    Interactive wizard to build APKs via Gradle and deploy them in parallel to connected devices.
    Intelligently routes Watch APKs to Watches and Phone APKs to Phones.
    """
    config = load_config()
    devices = config.get("devices", [])
    if not devices:
        print("❌ No devices in fleet.")
        return

    proj_dir = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    ALL_APPS = [
        {"id": "app-mobile-benchmark", "type": "Benchmark", "device": "Phone", "pkg": "kaist.iclab.benchmark", "task": ":app-mobile-benchmark:assembleDebug", "path": os.path.join(proj_dir, "app-mobile-benchmark", "build", "outputs", "apk", "debug", "EnPULSE-Mobile-Benchmark.apk")},
        {"id": "app-wearable-benchmark", "type": "Benchmark", "device": "Watch", "pkg": "kaist.iclab.benchmark", "task": ":app-wearable-benchmark:assembleDebug", "path": os.path.join(proj_dir, "app-wearable-benchmark", "build", "outputs", "apk", "debug", "EnPULSE-Watch-Benchmark.apk")},
        {"id": "app-mobile-tracker", "type": "Tracker", "device": "Phone", "pkg": "kaist.iclab.trackerSystem", "task": ":app-mobile-tracker:assembleDebug", "path": os.path.join(proj_dir, "app-mobile-tracker", "build", "outputs", "apk", "debug", "EnPULSE-Mobile.apk")},
        {"id": "app-wearable-tracker", "type": "Tracker", "device": "Watch", "pkg": "kaist.iclab.trackerSystem", "task": ":app-wearable-tracker:assembleDebug", "path": os.path.join(proj_dir, "app-wearable-tracker", "build", "outputs", "apk", "debug", "EnPULSE-Watch.apk")}
    ]

    print("\n📦 Which apps do you want to install?")
    print("1. All Apps (4 apps)")
    print("2. Benchmark Apps (Phone & Watch Benchmark)")
    print("3. Tracker Apps (Phone & Watch Tracker)")
    print("4. Phone Apps (Tracker & Benchmark)")
    print("5. Watch Apps (Tracker & Benchmark)")
    print("6. Select a specific single app")
    app_choice = input("Select an option (1-6) [1]: ").strip() or "1"
    
    selected_apps = []
    if app_choice == "1":
        selected_apps = ALL_APPS
    elif app_choice == "2":
        selected_apps = [a for a in ALL_APPS if a["type"] == "Benchmark"]
    elif app_choice == "3":
        selected_apps = [a for a in ALL_APPS if a["type"] == "Tracker"]
    elif app_choice == "4":
        selected_apps = [a for a in ALL_APPS if a["device"] == "Phone"]
    elif app_choice == "5":
        selected_apps = [a for a in ALL_APPS if a["device"] == "Watch"]
    elif app_choice == "6":
        for i, a in enumerate(ALL_APPS):
            print(f"{i+1}. {a['id']}")
        single_choice = input("Select app (1-4): ").strip()
        try:
            selected_apps = [ALL_APPS[int(single_choice) - 1]]
        except (ValueError, IndexError):
            pass

    if not selected_apps:
        print("❌ Invalid app choice.")
        return

    target_devices = select_target_devices(devices)
    if not target_devices:
        print("❌ No devices selected.")
        return

    # Check ADB connectivity and filter to connected devices only
    print(f"\n🔍 Checking ADB connectivity for {len(target_devices)} selected device(s)...")
    connected_devices = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(target_devices)) as executor:
        futures = {executor.submit(is_device_connected, d): d for d in target_devices}
        for future in concurrent.futures.as_completed(futures):
            dev = futures[future]
            if future.result():
                connected_devices.append(dev)

    # Maintain original selection order
    connected_devices = [d for d in target_devices if d in connected_devices]

    if not connected_devices:
        print("❌ No connected devices found on ADB. Please check Wireless Debugging / network connection.")
        return

    print(f"✅ Found {len(connected_devices)} connected device(s) online.")

    gradle_tasks = [a["task"] for a in selected_apps]
    print(f"\n🔨 Building APKs via Gradle: {' '.join(gradle_tasks)}")
    gradle_cmd = ["./gradlew"] + gradle_tasks
    
    res = subprocess.run(gradle_cmd, cwd=proj_dir, capture_output=True, text=True)
    if res.returncode != 0:
        print("❌ Gradle build failed!")
        print("\n" + "="*20 + " Gradle Error Log " + "="*20)
        err_output = (res.stderr or res.stdout or "").strip()
        lines = err_output.splitlines()
        if len(lines) > 25:
            print("...\n" + "\n".join(lines[-25:]))
        else:
            print("\n".join(lines))
        print("="*58 + "\n")
        return

    # Check APK existence & fallback resolution
    for app in selected_apps:
        if not os.path.exists(app["path"]):
            debug_apk_dir = os.path.join(proj_dir, app["id"], "build", "outputs", "apk", "debug")
            if os.path.exists(debug_apk_dir):
                apks = [os.path.join(debug_apk_dir, f) for f in os.listdir(debug_apk_dir) if f.endswith(".apk")]
                if apks:
                    app["path"] = apks[0]

        if not os.path.exists(app["path"]):
            print(f"❌ Built APK not found: {app['id']}")
            return

    print(f"\n🚀 Deploying to {len(connected_devices)} connected device(s) in parallel...")

    def install_to_device(device):
        name = device["name"]
        address = device["address"]
        device_type = device.get("type", "Phone")
        
        # Filter apps that match this device type
        apps_for_this_device = [a for a in selected_apps if a["device"] == device_type]
        
        if not apps_for_this_device:
            return name, True, "Skipped (No apps selected for this device type)"
        
        results_msg = []
        all_success = True
        
        for app in apps_for_this_device:
            success, out, err = run_adb(["-s", address, "install", "-r", "-d", "-t", app["path"]], timeout=None)
            
            # If signature mismatch occurs, automatically uninstall old version and reinstall
            raw_reason = (err or out or "").strip()
            if not (success and "Success" in out) and "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in raw_reason:
                pkg_name = app.get("pkg")
                if pkg_name:
                    run_adb(["-s", address, "uninstall", pkg_name], timeout=None)
                    success, out, err = run_adb(["-s", address, "install", "-r", "-d", "-t", app["path"]], timeout=None)
            
            if success and "Success" in out:
                results_msg.append(f"{app['id']} ✅")
            else:
                raw_reason = (err or out or "Unknown ADB installation error").strip()
                last_line = raw_reason.splitlines()[-1] if raw_reason.splitlines() else raw_reason
                results_msg.append(f"{app['id']} ❌ [Reason: {last_line}]")
                all_success = False
                
        return name, all_success, " | ".join(results_msg)

    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(connected_devices)) as executor:
        futures = {executor.submit(install_to_device, d): d for d in connected_devices}
        for future in concurrent.futures.as_completed(futures):
            results.append(future.result())

    results.sort(key=lambda x: x[0])
    print(f"\n📋 Deployment Results ({len(connected_devices)} connected device(s)):")
    for name, success, msg in results:
        if success:
            print(f"  ✅ {name}: {msg}")
        else:
            print(f"  ⚠️ {name}: {msg}")

# --- CLI Entrypoint ---

def interactive_menu():
    """
    Displays an interactive continuous terminal menu if the script is run without arguments.
    Allows the user to select and repeatedly run fleet commands.
    """
    while True:
        print("\n" + "=" * 60)
        print("              EnPULSE Fleet Manager Interactive Menu")
        print("=" * 60)
        print("1. Setup      (Pair and connect new wireless devices)")
        print("2. Rediscover (Auto-update ports after device restart) ← NEW")
        print("3. Status     (Check battery and benchmark status)")
        print("4. Reset      (Clear EnPULSE stats at the start of a run)")
        print("5. Pull       (Extract benchmark data and EnPULSE stats)")
        print("6. Install    (Build & Deploy APKs to all devices)")
        print("7. Exit")
        print("=" * 60)
        
        choice = input("Select an option (1-7): ").strip()
        if choice == "1":
            cmd_setup()
        elif choice == "2":
            cmd_rediscover()
        elif choice == "3":
            cmd_status()
        elif choice == "4":
            cmd_reset()
        elif choice == "5":
            cmd_pull()
        elif choice == "6":
            cmd_install()
        elif choice == "7" or choice.lower() == 'q':
            print("Exiting Fleet Manager.")
            break
        else:
            print("❌ Invalid option.")

def main():
    """
    Main entry point. Parses command line arguments if provided, 
    otherwise falls back to the interactive terminal menu.
    """
    if len(sys.argv) == 1:
        try:
            interactive_menu()
        except KeyboardInterrupt:
            print("\nGoodbye!")
        return

    parser = argparse.ArgumentParser(description="EnPULSE Fleet Manager")
    subparsers = parser.add_subparsers(dest="command", help="Command to run")
    
    subparsers.add_parser("setup",      help="Pair and connect to new wireless devices")
    subparsers.add_parser("rediscover", help="Auto-update ADB ports after device restart via mDNS / port scan")
    subparsers.add_parser("status",     help="Check battery and benchmark status of all devices")
    subparsers.add_parser("reset",      help="Clear EnPULSE stats at the start of a run (unplug first)")
    subparsers.add_parser("pull",       help="Pull benchmark data and EnPULSE stats from all devices")
    subparsers.add_parser("install",    help="Build and install benchmark APKs to all devices")
    
    args = parser.parse_args()
    
    if args.command == "setup":
        cmd_setup()
    elif args.command == "rediscover":
        cmd_rediscover()
    elif args.command == "status":
        cmd_status()
    elif args.command == "reset":
        cmd_reset()
    elif args.command == "pull":
        cmd_pull()
    elif args.command == "install":
        cmd_install()
    else:
        parser.print_help()

if __name__ == "__main__":
    main()
