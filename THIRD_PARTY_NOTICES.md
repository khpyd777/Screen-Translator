# Third-party notices

## Meta AI NLLB-200 distilled 600M

- Model: `facebook/nllb-200-distilled-600M`
- License: **CC-BY-NC 4.0** (non-commercial use only).
- Required attribution: Meta AI / NLLB Team, “No Language Left Behind: Scaling Human-Centered Machine Translation” (2022).
- ONNX INT8 export: Xenova.
- Mobile ONNX graph rewrite and shared-weight layout: boat1603.
- Pinned mirror: ADPer/nllb-200-distilled-600M-mobile, revision `c998583de40ac4331dce8e8d7254d4456696133a`.
- Model weights are not included in the APK. Users download or import the six model files separately.

Model repository: https://huggingface.co/ADPer/nllb-200-distilled-600M-mobile

## NLLB Android inference implementation

The pure-Kotlin tokenizer and ONNX inference orchestration in this application are adapted from the open-source Gloss Android project by ADPer0705, under the MIT License. Copyright (c) 2026 ADPer0705 / Gloss contributors.

MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the “Software”), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED “AS IS”, WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.

## ONNX Runtime

ONNX Runtime Android is distributed under the MIT License. See https://github.com/microsoft/onnxruntime/blob/main/LICENSE.

## Gson

Gson is distributed under the Apache License 2.0. See https://github.com/google/gson/blob/main/LICENSE.
