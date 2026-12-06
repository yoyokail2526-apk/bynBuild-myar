# Mayra AI — Android voice assistant

## Build
Push this project to GitHub. The workflow builds a debug APK on every push or via **Actions → Build Mayra AI APK → Run workflow**. Download the `Mayra-AI-APK` artifact.

## First launch
1. Open Mayra AI.
2. Open Settings and enter your Gemini API key.
3. Save, grant microphone permission, then tap the central microphone button.
4. Tap the button again to stop the session.

Model: `gemini-3.1-flash-live-preview` (Gemini Live API).

## Notes
- The microphone starts only after an explicit tap and runs as a foreground service with a persistent notification.
- The API key is stored in the app's private preferences. For a production release, use a backend-issued ephemeral token rather than embedding a long-lived API key in a client app.
- Requires internet access and a Gemini API key with Live API access.
- Audio input is streamed as 16 kHz PCM and audio output is played as 24 kHz PCM.
