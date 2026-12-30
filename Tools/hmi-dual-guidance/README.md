# Dual guidance

Optional HMI+ module, experimental. It keeps a native route and the iPhone's guidance (Waze, Apple Maps and others in CarPlay) running at the same time. The factory system stops one when the other starts, but predictive functions such as Intelligent Hybrid need a native route.

- While a native route is active, the module hides "the iPhone is guiding" from the car.
- While the iPhone is guiding, it holds back the single message that announces the native route to the iPhone. Calls, music and Siri always go through.

Enter the destination in both systems.

**Compatibility:** firmware 1989, HMI `H42.325.153` only. Tried in one parked Leon eHybrid: both guidances ran together and Intelligent Hybrid stayed active. Not tested while driving or during a route recalculation.

**Build:** compile `src` with the class path from the [build guide](../../BUILD.md), then package it as described in [Build a Java module](../../docs/EXTENDING.md#build-a-java-module) with:

```
Moi3-Module-Id: double-guidage
Moi3-Module-Class: moi3.doubleguidage.DoubleGuidage
```

Place the JAR in `HMI+/modules` on the USB stick before installing.

**Switch off:** create an empty file `HMI+/double-guidage.off` on the stick and leave it plugged in. The module writes a log to `HMI+/logs`.

The sources were reconstructed from the compiled module with Claude. They give the same bytecode instructions. The log messages are in French.
