# Custom feature patch area (SHO V1.1)

Add independent Kotlin features under:
`app/src/main/java/com/neural/trigger/sho/custom/`

Contract:
- Implement `ShoButtonFeature`.
- Give each feature a unique `id`.
- Store its own enable/disable preference.
- A disabled feature must not change the main button.
- Register it in `ShoFeatureRegistry` from your app initialization/UI.
- Keep manual user actions only. Do not add automatic game-target scanning or auto-touch.

Color Magic currently supplies a separate preference and feature class. Its switch/color picker
still needs to be connected to the Settings UI and the floating button's drawable in a future
integration patch; this package does not claim that UI wiring is complete.
