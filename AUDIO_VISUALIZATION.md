# Phase 3 audio visualization

Voice Mode visualizes normalized envelopes and low/mid/high energy proxies that the existing 16 kHz microphone pipeline derives from echo-processed PCM. It does not open another microphone, record raw samples for the orb, write transcripts, or change Vosk or speech gating. The visual envelope and band values are accepted only for the active capture and interruption generation; stale, muted, stopped or denied input settles to zero. No FFT has been added to the real-time capture thread; the existing efficient band method is intentionally used.

Gemini playback can use measured amplitude only when the service has valid PCM playback-head timing; the renderer does not synthesize missing output bands. Android/external TTS callbacks can show the real speaking state, not a claimed waveform. Changing amplitude response affects presentation only.
