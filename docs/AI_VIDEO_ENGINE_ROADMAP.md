# AI Video Engine — Android-first roadmap

## Product direction
Build a native Android short-video creation app with a platform-independent project format. The first release must work without a mandatory subscription and must not send users to external generator websites.

## Architecture
- **Project model:** scenes, characters, dialogue, shot type, camera motion, timing, aspect ratio and export settings.
- **Android app:** project editor, character/scene manager, preview and export.
- **Local media pipeline:** image/video assets, Android TextToSpeech availability check, audio mixing and Media3-based rendering.
- **Generation backends:** interfaces only in the Android MVP. A later desktop companion can expose a local network API and run heavyweight open models on the user's NVIDIA GPU.
- **Future AI modules:** image generation, image-to-video, character consistency, expressive Russian TTS, lip sync. Each module must be selected only after checking Android compatibility, Russian quality, license, memory and compute requirements.

## Android-first milestones
1. **Foundation:** add typed project/scene/character/dialogue models and validation. No paid API dependency.
2. **Project editor:** create/save/open projects and edit scene order and dialogue.
3. **Voice prototype:** inspect installed Android TTS engines and Russian voices; allow preview before choosing. Do not claim expressive quality until tested on device.
4. **Offline video assembly:** render a short vertical test from local stills, motion presets, dialogue audio and captions.
5. **AI integration:** add optional model adapters only when a tested model can run on-device or on the user's own computer.
6. **Desktop expansion:** keep the project format stable and add a local desktop rendering/generation service.

## Honest constraints
- This foundation does not itself generate photorealistic moving humans.
- Heavy text-to-video models are not assumed to run on an Android handset.
- Android system TTS availability and voice quality vary by device and installed voice data.
- No paid/cloud API is required by the project model. Optional future backends must be clearly labelled.

## Acceptance criteria for the first usable prototype
- Create a project with at least three scenes.
- Add reusable character profiles and Russian dialogue.
- Save and reopen the project locally.
- Preview available Russian TTS before generating speech.
- Export a vertical MP4 using local assets without requiring a subscription or opening a browser.
