# Arabic wake-word Phase 1 — model evaluation

**Decision date:** 2026-12-25  
**Target phrase:** يا سفلوح  
**Status:** Research spike completed; no production wake-word engine selected.

## Executive result

Do not integrate the currently published sherpa-onnx KWS models as-is. The upstream KWS model catalog currently lists Chinese and English models, not an Arabic model. Its open-vocabulary KWS decoder can customize phrases only within the vocabulary/acoustic coverage of the underlying trained transducer; it does not make an English model understand Arabic.

A separate Arabic streaming ASR model is available in sherpa-onnx-compatible ONNX format, but it is not a wake-word model. The reviewed FastConformer model is large (approximately 456 MB encoder plus decoder/joiner/tokens), has about 1.04 seconds of lookahead, and was trained primarily on Quranic recitation with a small Egyptian Arabic component. It is not a responsible drop-in choice for low-power, always-on Tunisian wake-word detection.

Therefore **no model/runtime dependency is added in this phase**, and the existing production WakeWordService remains unchanged.

## Options evaluated

| Option | Finding | Decision |
|---|---|---|
| sherpa-onnx pre-trained KWS | Published KWS catalog lists Chinese and English models; no Arabic model found. | Reject as-is for "يا سفلوح". |
| sherpa-onnx open-vocabulary KWS | Allows custom keyword text with a compatible streaming transducer, but still depends on the model's language/token/acoustic coverage. | Revisit only with a suitable Arabic-trained streaming model. |
| Arabic streaming ASR via sherpa-onnx | An Arabic FastConformer streaming export exists, but the reviewed model is hundreds of MB and trained mainly for Quranic recitation/Egyptian Arabic, not Tunisian keyword spotting. | Research baseline only; not selected for always-on use. |
| Custom-trained KWS | A dedicated small model trained for the exact phrase and speaker/pronunciation variants is the most appropriate local route. WeKws is a candidate training toolkit, but its export/runtime compatibility and license must be validated in a reproducible spike. | Preferred next experiment. |
| Current Android SpeechRecognizer loop | Already wired to the app, but may depend on the installed recognition provider/network and is not guaranteed low-power or fully offline. | Keep only as an explicitly labelled temporary fallback; do not claim local/offline wake detection. |

## Evidence reviewed

- sherpa-onnx KWS documentation and current pretrained model list: https://k2-fsa.github.io/sherpa/onnx/kws/index.html
- sherpa-onnx explanation of open-vocabulary KWS and model dependency: https://github.com/k2-fsa/sherpa/blob/master/docs/source/onnx/kws/index.rst
- sherpa-onnx Arabic-compatible model listing: https://k2-fsa.github.io/sherpa/onnx/pretrained_models/
- Reviewed Arabic streaming model card (model size, lookahead and training-domain caveats): https://huggingface.co/dev-ahmedhany/stt_ar_fastconformer_hybrid_large_streaming_pcd_v1.1-sherpa
- WeKws project overview: https://github.com/wenet-e2e/wekws

## Recommended Phase 1 implementation sequence

1. **Lock the wake phrase and variants.** Primary phrase: "يا سفلوح". Test natural Tunisian pronunciations such as "يا سفلوح" spoken quickly, "سفلوح", and phrase-in-noise cases. Do not broaden the accepted phrase without measuring false activations.
2. **Collect an opt-in, local evaluation corpus.** Record multiple speakers where possible, quiet and noisy rooms, near/far microphone distances, and negative samples containing ordinary Arabic/Tunisian conversation that does not call SAFLOUH. Keep recordings local and obtain explicit consent from each speaker.
3. **Train or commission a compact KWS model.** Evaluate WeKws or another toolkit with documented ONNX/Android export support. The output must be a real acoustic wake-word detector, not a text matcher over a general ASR transcript.
4. **Create a standalone Android benchmark app/module.** Feed PCM frames from AudioRecord into the candidate model; report detections, missed detections, false accepts per hour, CPU, memory, thermal behavior, and battery drain. Do not wire it into the production service yet.
5. **Pass a release gate before integration.** Require reproducible results on the target Android phone, screen-off foreground operation, low false-accept rate over long negative-audio runs, and acceptable resource use. Record model hash, license, model size, ABI, and benchmark device.
6. **Only then integrate** a WakeWordEngine abstraction into WakeWordService, with a single microphone owner and explicit transitions to post-wake command capture.

## Data and acceptance gate

The first dataset should include:
- Positive examples of the exact phrase from the intended user and several consenting speakers, with natural speed and intonation variation.
- Hard negatives: common Tunisian Arabic phrases that sound similar, conversations mentioning "سفلوح" without addressing it, TV/radio speech, silence, wind, and household noise.
- A held-out test set recorded on the actual target phone; do not use training clips as the only validation.

Report at minimum:
- True accepts / total positive trials.
- False accepts per hour on negative audio.
- Median and 95th-percentile detection latency.
- CPU utilization, memory, temperature, and battery impact over a sustained test.
- Behavior after screen off, audio route changes, notification Stop, permission revocation, and incoming calls.

Suggested initial engineering gate (to be agreed after the first corpus run): at least 95% true accepts on clean held-out trials, no more than one false accept in an 8-hour negative-audio test, and no sustained thermal throttling. These are proposed targets, not measured results.

## Explicit non-claims

- No Arabic KWS model has been validated on the user's phone.
- No local/offline wake detection is implemented by this research note.
- No APK has been built or device-tested as part of this spike.
- A successful CI build is not evidence of wake-word accuracy or battery performance.

## Next required input

To train and tune a personalized "يا سفلوح" detector, the project needs an opt-in set of voice recordings from the intended speaker (plus negative audio). Until that corpus and a compatible model are available, keep the production service unchanged rather than shipping a misleading always-on feature.
