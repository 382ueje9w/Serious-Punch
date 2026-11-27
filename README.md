# Serious Punch Combat (Fabric, Minecraft 26.3)

## Build (you need Java 25 + internet)
1. Install JDK 25 and (optionally) IntelliJ.
2. In this folder run `gradle wrapper` once, then `./gradlew build` (Windows: `gradlew.bat build`).
3. Take `build/libs/serious-punch-1.0.0.jar` and put it in `.minecraft/mods` together with **Fabric API 0.155.0+26.3** and Fabric Loader 0.19.5.

If Gradle or the compiler reports an error, paste it to Claude and it can be fixed quickly - this source has NOT been compiled yet.

## Controls (only active in THIRD PERSON, no menu open)
| Key | Action |
|---|---|
| Left click (M1) | 4-hit chain; 4th hit launches/ragdolls the target |
| M1 x3, jump, M1 | Downward foot slam |
| Hold M1 + Space | Uppercut |
| 1 / 2 / 3 / 4 | Move 1-4 (Normal Punch, Consecutive Punches, Shove, Uppercut) |
| F (hold) | Block |
| Q + W/A/S/D | Front / left / back / right dash (Q alone = front) |
| G | Awaken when the meter is full; 1-4 become Omni-Directional Punch, Serious Punch, Table Flip, Death Counter |

Moves use the normal hotbar keys (1-4), and while the mod is active they don't change your selected slot (keys 5-9 and scrolling still work). Block, dash and awaken can be rebound under Controls > Serious Punch Combat.
In first person everything is vanilla. While active, left click no longer mines blocks (switch to first person to mine).
