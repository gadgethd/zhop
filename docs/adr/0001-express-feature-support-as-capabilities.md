# 1. Express feature support as capabilities, not driver checks

Date: 2026-12-06 · Status: accepted

## Context
The UI compared `profile.driver` against `DriverType.MOONRAKER` or `BAMBUDDY` to decide whether to show the bed mesh, queue pause, maintenance actions, and Klipper config. Every new feature repeated the same comparison, and adding a third driver would silently hide or expose the wrong controls. The driver already had a `Capability` set, but several UI paths bypassed it.

## Decision
Drivers declare UI-relevant feature support in `Capability`; screens read capabilities from the latest snapshot. `DriverType` remains a persistence and driver-selection key, not a feature switch. Driver-specific names and address labels live in one UI mapping (`DriverLabels.kt`). Features with no UI and no driver implementation are removed from the capability enum.

## Consequences
+ One place to add a feature gate; a driver cannot expose a control it does not implement.
+ The UI no longer needs to know which protocol produced a snapshot.
+ Capability names must stay meaningful; empty speculative values are removed rather than retained.
- Drivers must keep their capability sets accurate when adding or removing an endpoint.
- The capability set describes support, not current reachability; connection state remains separate.

## Rejected
- Keep `when (profile.driver)` in each screen: adds a hidden edit in every new feature and makes driver identity a UI concern.
- Put a boolean per feature on `PrinterProfile`: mixes user preferences with protocol support and requires migrating saved profiles.
