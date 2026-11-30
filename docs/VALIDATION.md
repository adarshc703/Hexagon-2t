# Validation gates

## CI compile and packaging gate
- [ ] Snapdragon toolchain build exits 0.
- [ ] CPU and HTP shared libraries are produced.
- [ ] Gradle `assembleDebug` exits 0.
- [ ] APK contains arm64-v8a CPU and HTP libraries.
- [ ] APK installs on the target device.

## Device CPU gate
- [ ] App launches offline.
- [ ] Import a small GGUF model (start with a 0.5B–1B quantized model).
- [ ] Model loads with CPU backend and generates a non-empty response.
- [ ] No missing shared-library errors.

## Device HTP gate
- [ ] Runtime exposes an HTP device.
- [ ] Qualcomm FastRPC/HTP session initializes successfully.
- [ ] Logs identify HTP device/session (for example HTP0).
- [ ] llama.cpp reports one or more layers offloaded to HTP.
- [ ] Prompt evaluation and token generation complete successfully.
- [ ] Compare CPU and HTP runs with identical settings.

A library being present in the APK, an HTP device appearing in a registry, or a successful APK build is not sufficient evidence of NPU inference. Require successful session initialization and actual tensor/layer offload.
