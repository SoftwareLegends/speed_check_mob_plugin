import type { ExpoConfig } from '@expo/config-types';
import withFastlinkSpeedTest, {
  addCoreDependency,
  addJitpackRepo,
  CORE_COORDINATE,
  validateProps,
} from '../index';

// Shape of the Groovy files `npx expo prebuild` generates (SDK 50+ template, trimmed).
const PROJECT_GRADLE = `buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath('com.android.tools.build:gradle')
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
    }
}
`;

const APP_GRADLE = `apply plugin: "com.android.application"

android {
    namespace 'com.example.app'
}

dependencies {
    implementation("com.facebook.react:react-android")
}
`;

const MANIFEST = { manifest: { $: { 'xmlns:android': 'http://schemas.android.com/apk/res/android' } } };

type ModName = 'projectBuildGradle' | 'appBuildGradle' | 'gradleProperties' | 'manifest';

function baseConfig(): ExpoConfig {
  return {
    name: 'app',
    slug: 'app',
    // Secrets an app may keep in its own config; the plugin must never copy them into native files.
    extra: { speedtest: { baseUrl: 'https://secret-host.example', username: 'secret-user', password: 'secret-pass' } },
  };
}

async function runMod(config: ExpoConfig, mod: ModName, modResults: unknown): Promise<any> {
  const fn = (config as any).mods.android[mod];
  const out = await fn({
    ...config,
    modResults,
    modRequest: { platform: 'android', modName: mod, projectRoot: '/tmp/app', platformProjectRoot: '/tmp/app/android', introspect: false },
  });
  return out.modResults;
}

async function prebuild(config: ExpoConfig, inputs = { project: PROJECT_GRADLE, app: APP_GRADLE, props: [] as any[] }) {
  return {
    project: (await runMod(config, 'projectBuildGradle', { contents: inputs.project, language: 'groovy' })).contents as string,
    app: (await runMod(config, 'appBuildGradle', { contents: inputs.app, language: 'groovy' })).contents as string,
    props: (await runMod(config, 'gradleProperties', inputs.props)) as any[],
    manifest: await runMod(config, 'manifest', JSON.parse(JSON.stringify(MANIFEST))),
  };
}

const count = (s: string, needle: string) => s.split(needle).length - 1;

describe('fastlink-speedtest expo config plugin', () => {
  it('adds the JitPack repo, core dependency, version and permissions', async () => {
    const out = await prebuild(withFastlinkSpeedTest(baseConfig(), { coreVersion: '1.0.3' }));

    expect(out.project).toMatchSnapshot('android/build.gradle');
    expect(out.app).toMatchSnapshot('android/app/build.gradle');
    expect(out.props).toContainEqual({ type: 'property', key: 'FASTLINK_VERSION', value: '1.0.3' });
    const perms = out.manifest.manifest['uses-permission'].map((p: any) => p.$['android:name']);
    expect(perms).toEqual(expect.arrayContaining(['android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE']));
  });

  it('is idempotent: running the mods twice writes each line exactly once', async () => {
    const config = withFastlinkSpeedTest(baseConfig());
    const first = await prebuild(config);
    const second = await prebuild(config, { project: first.project, app: first.app, props: first.props });

    expect(second.project).toBe(first.project);
    expect(second.app).toBe(first.app);
    expect(count(second.project, 'https://jitpack.io')).toBe(1);
    expect(count(second.app, CORE_COORDINATE)).toBe(1);
    expect(second.props.filter((p) => p.key === 'FASTLINK_VERSION')).toHaveLength(1);
  });

  it('updates the version in place when coreVersion changes', async () => {
    const first = await prebuild(withFastlinkSpeedTest(baseConfig(), { coreVersion: '1.0.2' }));
    const second = await prebuild(withFastlinkSpeedTest(baseConfig(), { coreVersion: '1.1.0' }), {
      project: first.project,
      app: first.app,
      props: first.props,
    });
    expect(second.props.filter((p) => p.key === 'FASTLINK_VERSION')).toEqual([{ type: 'property', key: 'FASTLINK_VERSION', value: '1.1.0' }]);
  });

  it('never writes credentials or the base URL into generated native files', async () => {
    const out = await prebuild(withFastlinkSpeedTest(baseConfig()));
    const all = [out.project, out.app, JSON.stringify(out.props), JSON.stringify(out.manifest)].join('\n');
    for (const secret of ['secret-host.example', 'secret-user', 'secret-pass']) {
      expect(all).not.toContain(secret);
    }
  });

  it('rejects credentials / baseUrl as plugin props', () => {
    for (const key of ['baseUrl', 'username', 'password']) {
      expect(() => withFastlinkSpeedTest(baseConfig(), { [key]: 'x' } as any)).toThrow(/startTest\(\) at runtime/);
    }
  });

  it('rejects a coreVersion that could inject Gradle code', () => {
    expect(() => validateProps({ coreVersion: '1.0"; evil()' })).toThrow(/invalid coreVersion/);
    expect(validateProps(undefined)).toEqual({ coreVersion: '1.0.2' });
  });

  it('refuses Kotlin DSL build files instead of corrupting them', async () => {
    const config = withFastlinkSpeedTest(baseConfig());
    await expect(runMod(config, 'projectBuildGradle', { contents: '', language: 'kt' })).rejects.toThrow(/Groovy/);
  });
});

describe('package entry (app.plugin.js)', () => {
  it('is resolved by Expo as a static plugin and registers the Android mods', () => {
    // `npm test` builds plugin/build first (see package.json), so this exercises the shipped entry point.
    const { withPlugins } = require('@expo/config-plugins');
    const root = require('path').resolve(__dirname, '../../..');
    const config = withPlugins({ ...baseConfig(), _internal: { projectRoot: root } }, [['./app.plugin.js', { coreVersion: '1.0.2' }]]);
    expect(Object.keys(config.mods.android).sort()).toEqual(['appBuildGradle', 'gradleProperties', 'manifest', 'projectBuildGradle']);
  });
});

describe('gradle helpers', () => {
  it('leaves an existing jitpack declaration alone', () => {
    const src = PROJECT_GRADLE.replace('mavenCentral()\n    }\n}', "mavenCentral()\n        maven { url 'https://www.jitpack.io' }\n    }\n}");
    expect(addJitpackRepo(src)).toBe(src);
  });

  it('still adds JitPack to allprojects when it is only declared in buildscript.repositories', () => {
    const src = PROJECT_GRADLE.replace(
      'mavenCentral()\n    }\n    dependencies',
      "mavenCentral()\n        maven { url 'https://www.jitpack.io' }\n    }\n    dependencies",
    );
    const out = addJitpackRepo(src);
    const allprojects = out.slice(out.indexOf('allprojects'));
    expect(allprojects).toContain("maven { url 'https://jitpack.io' }");
    expect(addJitpackRepo(out)).toBe(out);
  });

  it('ignores a commented-out jitpack line', () => {
    const src = PROJECT_GRADLE.replace('mavenCentral()\n    }\n}', "mavenCentral()\n        // maven { url 'https://jitpack.io' }\n    }\n}");
    expect(count(addJitpackRepo(src), "\n        maven { url 'https://jitpack.io' }")).toBe(1);
  });

  it('does not use a repositories block outside allprojects', () => {
    const src = 'allprojects {\n    group = "x"\n}\n\nsubprojects {\n    repositories {\n        google()\n    }\n}\n';
    const out = addJitpackRepo(src);
    expect(out.startsWith(src)).toBe(true); // original untouched, new allprojects block appended
    expect(count(out, 'https://jitpack.io')).toBe(1);
  });

  it('removes hand-duplicated generated blocks', () => {
    const once = addJitpackRepo(PROJECT_GRADLE);
    const lines = once.split('\n');
    const b = lines.findIndex((l) => l.includes('@generated begin'));
    lines.splice(b, 0, ...lines.slice(b, b + 3));
    expect(addJitpackRepo(lines.join('\n'))).toBe(once);
  });

  it('appends allprojects/dependencies blocks when missing', () => {
    expect(count(addJitpackRepo('buildscript {}\n'), 'https://jitpack.io')).toBe(1);
    expect(count(addJitpackRepo(addJitpackRepo('buildscript {}\n')), 'https://jitpack.io')).toBe(1);
    expect(count(addCoreDependency(addCoreDependency('android {}\n')), CORE_COORDINATE)).toBe(1);
  });
});
