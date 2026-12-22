# 更新记录

## 1.3.1 - Translation response and restrained glass UI
- Online and offline translation are explicit modes. Online failure no longer starts a potentially slow offline model download.
- Online requests are bounded to about 4.8 seconds and try Google then MyMemory.
- First offline model download is bounded to 90 seconds; one-line offline translation is bounded to 8 seconds.
- Reduced translation concurrency to mitigate public endpoint throttling.
- Increased the width allowance for Chinese overlay labels.
- Replaced saturated lavender glass with a restrained graphite frosted-glass appearance and a narrower reflective frame edge.

## 1.3.0 - Translation stability
- Added time limits for public translation endpoints and ML Kit model preparation.
- Improved progressive line-by-line overlay rendering.
- Improved translated-label width to reduce clipping.
