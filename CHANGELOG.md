# 更新记录

## v1.3.5 - Liquid Glass refresh, reliable model requests and persistent drag handle
- Rebuilt the complete app screen with layered translucent panels, subtle highlight strokes, navy glass surfaces and blue-violet-cyan reflections inspired by Apple's Liquid Glass direction.
- Replaced the oval move control with a compact rectangular “调整位置” grip attached to the translation frame's upper-right edge; it follows the frame when moved or resized.
- Stopped hiding the move grip during screenshot refresh. The OCR/translation layer alone is hidden briefly, so a refresh no longer cancels an in-progress drag gesture.
- Changed offline model requests to the official Translator.downloadModelIfNeeded API; verify Chinese and Japanese models with RemoteModelManager afterward.
- Added Android validated-network checks before downloads, per-model 2-minute timeouts, and clear errors when Google model services cannot be reached.
- Removed misleading download percentage presentation; the Android ML Kit task API does not expose a true byte-progress callback to the app.

## v1.3.4 - Refined overlay, verified offline models and atomic refresh
- Replaced the main screen styling with a midnight-navy palette and violet/cyan accents.
- Removed the wide live-status bar above the translation frame and added compact position/resize controls.
- Added ML Kit RemoteModelManager model verification and atomic translation replacement.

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
