# How MOI3 vehicle data reaches HMI+ tiles

HMI+ displays readings that the infotainment firmware makes available to its applications. Available readings depend on the vehicle’s equipment, configuration and firmware.

## From the vehicle to the tiles

```mermaid
flowchart LR
    Vehicle["Vehicle controllers"] --> Gateway["Vehicle gateway and head unit"]
    Gateway --> Services["Factory HMI services · DSI, RSI and ASL"]
    Services --> Feed["HMI+ vehicle data feed"]
    Feed --> Tiles["Visible Home tiles"]
```

The head unit decodes vehicle messages and exposes the readings through its factory services. HMI+ requests the readings used by visible tiles and preserves their units and validity. When a reading is unavailable, its page can show `--`. Some pages retain the last valid value during a short gap without changing its original timestamp.

## Examples

| Reading | Where HMI+ gets it |
| --- | --- |
| Engine speed and gearbox oil temperature | Factory vehicle-state updates through DSI. |
| Vehicle speed, acceleration and steering | RSI driving-state resources. The real-speed dial uses the vehicle-reported DSI value. |
| Per-wheel tyre pressure | The factory tyre display through ASL `CarTires`. The vehicle must have Direct TPMS. |
| 12 V voltage and high-voltage battery charge | Factory voltage and battery services. The Electrical page displays 12 V supply voltage, and the Energy page displays high-voltage battery charge as a percentage. |
| Trip and electrical consumption | Factory driving statistics and trip data. The tile uses the reported unit, such as kW or kWh/100 km. |

## Source files

- [LiveTileSource.java](../Tools/hmi-local/overlay/performance/src/moi3/performance/LiveTileSource.java) connects visible tiles to vehicle readings.
- [VehicleReadings.java](../Tools/hmi-local/overlay/performance/src/moi3/performance/VehicleReadings.java) handles display values and units.
- [Extending HMI+](EXTENDING.md) explains how to add a tile page.
