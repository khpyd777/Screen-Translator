# 更新记录

## v1.3.4 - Refined overlay, verified offline models and atomic refresh
- Replaced the main screen styling with a midnight-navy palette and violet/cyan accents.
- Removed the wide live-status bar above the translation frame. Added a compact top-left “移动调整位置” drag label inside the frame and a diagonal-arrow resize grip at the lower-right corner.
- Switched offline model preparation to ML Kit RemoteModelManager, with per-model download stages, post-download verification, and actual downloaded-model checks when the app opens.
- Download the Chinese target model and Japanese source model; English is built into ML Kit and is not incorrectly requested as a remote model.
- Show the underlying model-download failure reason in the app instead of swallowing it behind a generic message.
- Translate the complete OCR frame and atomically replace the previous set of translated labels once per pass, rather than clearing/repainting after every returned line.
- Keep a 2-second target scan interval and reuse cached translations to reduce unnecessary network calls.

## v1.3.3 - Offline models, overlay opacity and glass UI
- Added an in-app download step for ML Kit translation models.
- Connected the translation overlay opacity slider to the overlay window alpha.
- Rendered translated labels at OCR text-box coordinates.
- Kept online and on-device offline translation as explicit modes.

## v1.3.1 - Translation response and restrained glass UI
- Online and offline translation are explicit modes. Online failure no longer starts a potentially slow offline model download.
- Online requests are bounded to about 4.8 seconds and try Google then MyMemory.
- One-line offline translation is bounded to 8 seconds.
- Reduced translation concurrency to mitigate public endpoint throttling.

## v1.3.0 - Translation stability
- Added time limits for public translation endpoints and ML Kit model preparation.
- Improved translated-label width to reduce clipping.
