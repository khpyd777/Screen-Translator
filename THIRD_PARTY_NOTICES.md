# Third-party notices

## Online translation services

This application does not bundle an offline translation model or local translation weights.

- Google lightweight translation endpoint: `translate.googleapis.com`
- MyMemory translation API: `api.mymemory.translated.net`

These are online public services. Their availability, rate limits, and terms are controlled by the respective providers. The application uses one as a primary endpoint and the other as a fallback.

## Text recognition

The application uses Google ML Kit Text Recognition for Latin and Japanese OCR. The ML Kit libraries are delivered through their Android SDK dependencies; no OCR model files are bundled manually in this repository.
