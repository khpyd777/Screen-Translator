# 更新记录

## v1.3.3 - Offline models, overlay opacity and glass UI
- Added an in-app download step for English-to-Chinese and Japanese-to-Chinese ML Kit translation models, with progress status and retry after failure. Models are downloaded on demand by Google Play services and are not bundled in the APK.
- Connected the translation overlay opacity slider to the overlay window alpha while keeping the glass controls readable.
- Rendered translated labels at the OCR text-box coordinates and height so the translation stays over the original text instead of being shifted down.
- Refined the main interface, buttons, floating title bar and selection frame with a restrained graphite frosted-glass treatment and reflective highlights.
- Kept online translation and on-device offline translation as explicit modes, with bounded requests and progressive line rendering.

## v1.3.1 - Translation response and restrained glass UI
- Online and offline translation are explicit modes. Online failure no longer starts a potentially slow offline model download.
- Online requests are bounded to about 4.8 seconds and try Google then MyMemory.
- First offline model download is bounded to 90 seconds; one-line offline translation is bounded to 8 seconds.
- Reduced translation concurrency to mitigate public endpoint throttling.
- Increased the width allowance for Chinese overlay labels.
- Replaced saturated lavender glass with a restrained graphite frosted-glass appearance and a narrower reflective frame edge.

## v1.3.0 - Translation stability
- Added time limits for public translation endpoints and ML Kit model preparation.
- Improved progressive line-by-line overlay rendering.
- Improved translated-label width to reduce clipping.
