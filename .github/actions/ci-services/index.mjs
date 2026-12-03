import path from 'node:path';
import os from 'node:os';
import { dependencyCache, uploadReports } from './services.mjs';

try {
  const mode = process.env.INPUT_MODE;
  if (mode === 'reports') {
    const { DefaultArtifactClient } = await import('@actions/artifact');
    await uploadReports({
      workspace: process.env.GITHUB_WORKSPACE,
      kind: process.env.INPUT_KIND || 'unit',
      name: process.env.INPUT_NAME || 'verification-reports',
      client: new DefaultArtifactClient(),
    });
  } else if (mode === 'ui-screenshots') {
    const { DefaultArtifactClient } = await import('@actions/artifact');
    const { existsSync } = await import('node:fs');
    const root = path.join(process.env.GITHUB_WORKSPACE, '.ci-ui-evidence');
    const files = ['home.png', 'chat.png', 'voice.png', 'settings.png', 'SOURCE_COMMIT']
      .map(name => path.join(root, name));
    const extended = [
      'coding.png', 'setup.png', 'chat-history.png', 'chat-history-results.png', 'controls.png', 'memory.png', 'permissions.png',
      'hands-free.png', 'privacy-shield.png', 'tools.png', 'tools-no-results.png', 'personalization.png', 'ai-providers.png',
      'voice-enrollment-denied.png', 'notification-history-denied.png',
      'home-light.png', 'chat-light.png', 'home-amoled.png', 'chat-amoled.png',
      'home-wide.png', 'chat-wide.png', 'tools-wide.png',
      'emulator-launch-observations.txt', 'emulator-window-frame-metrics.txt',
    ].map(name => path.join(root, name)).filter(file => existsSync(file));
    const result = await new DefaultArtifactClient().uploadArtifact(
      process.env.INPUT_NAME || 'jarvis-ui-screenshots', [...files, ...extended], root, { retentionDays: 14 },
    );
    if (!result.id) throw new Error('No UI screenshot artifact ID');
    console.log('Verified screenshot artifact ID', result.id);
  } else if (mode === 'verified-debug-apk') {
    const { DefaultArtifactClient } = await import('@actions/artifact');
    const root = path.join(process.env.GITHUB_WORKSPACE, 'Part 7/app/build/outputs/apk/debug');
    const files = ['app-debug.apk', 'app-debug.apk.sha256', 'SOURCE_COMMIT'].map(name => path.join(root, name));
    const result = await new DefaultArtifactClient().uploadArtifact('tested-debug-apk', files, root, { retentionDays: 3 });
    if (!result.id) throw new Error('No APK artifact ID');
    console.log('Verified APK artifact ID', result.id);
  } else {
    await dependencyCache({
      mode,
      home: process.env.GRADLE_USER_HOME || path.join(os.homedir(), '.gradle'),
      key: process.env.INPUT_KEY,
      event: process.env.GITHUB_EVENT_NAME,
      ref: process.env.GITHUB_REF,
      client: await import('@actions/cache'),
    });
  }
} catch {
  console.error('CI report/cache action failed. No upload success is claimed; inspect the preceding step.');
  process.exitCode = 1;
}
