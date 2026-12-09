# WinLayer (working title)

A from-scratch Windows compatibility layer for Android, designed first for
8 GB RAM devices (target: Galaxy S24, Snapdragon 8 Gen 3).

Goal: run Steam indie 3D games on the phone with a memory governor built in
from day one, instead of bolted on afterwards.

## Architecture
- Runtime components (fetched and pinned by the build pipeline, NOT vendored
  in this repo; each keeps its own license): Wine, Box64, DXVK, Turnip (Mesa)
- Original code in this repo (MIT, see LICENSE):
  - Android launcher / container manager app
  - Memory governor: watches guest processes and pages out cold anonymous
    memory with MADV_PAGEOUT, tuned for zRAM + storage swap on 8 GB devices
  - Reproducible rootfs build pipeline

## First target titles
- PUKEY GODDESS SHOT TRICK (Steam App 4150720, Unreal Engine 5, Steam Deck Verified)
- One More Lawn Demo (Steam App 5435400, DirectX 11)

## Status
Design phase / M1 (minimal harness). See DESIGN.md.
