import {
  AndroidConfig,
  ConfigPlugin,
  createRunOncePlugin,
  withAppBuildGradle,
  withGradleProperties,
  withProjectBuildGradle,
} from '@expo/config-plugins';

/**
 * Expo config plugin for fastlink-speedtest-expo (Android).
 *
 * Wires the native core SDK into `npx expo prebuild` output:
 * - JitPack repository in android/build.gradle (allprojects.repositories)
 * - core dependency in android/app/build.gradle (skipped when the app includes the core as a local project)
 * - FASTLINK_VERSION in android/gradle.properties (read by the Expo module and the app dependency)
 * - INTERNET + ACCESS_NETWORK_STATE permissions
 *
 * Credentials and the base URL are NOT plugin props: they are passed to `startTest()` at runtime,
 * so nothing secret is ever written into native files or the APK.
 */
export type FastlinkSpeedTestPluginProps = {
  /** Version of com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-core. */
  coreVersion?: string;
};

export const DEFAULT_CORE_VERSION = '1.0.2';
export const JITPACK_URL = 'https://jitpack.io';
export const CORE_COORDINATE = 'com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-core';
export const VERSION_PROPERTY = 'FASTLINK_VERSION';
export const PERMISSIONS = ['android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE'];

const TAG = 'fastlink-speedtest';
const BEGIN = `// @generated begin ${TAG}`;
const END = `// @generated end ${TAG}`;
const RUNTIME_ONLY_KEYS = ['baseUrl', 'username', 'password', 'credentials', 'token'];
const VERSION_RE = /^[A-Za-z0-9][A-Za-z0-9._+-]*$/;

export function validateProps(props: unknown): Required<FastlinkSpeedTestPluginProps> {
  const p = (props ?? {}) as Record<string, unknown>;
  const leaked = RUNTIME_ONLY_KEYS.filter((k) => k in p);
  if (leaked.length) {
    throw new Error(
      `fastlink-speedtest-expo: ${leaked.join(', ')} must not be plugin props (they would be baked into the app). ` +
        'Pass them to startTest() at runtime instead.',
    );
  }
  const coreVersion = p.coreVersion === undefined ? DEFAULT_CORE_VERSION : p.coreVersion;
  if (typeof coreVersion !== 'string' || !VERSION_RE.test(coreVersion)) {
    throw new Error(`fastlink-speedtest-expo: invalid coreVersion ${JSON.stringify(coreVersion)}`);
  }
  return { coreVersion };
}

function block(indent: string, lines: string[]): string[] {
  return [indent + BEGIN, ...lines.map((l) => indent + l), indent + END];
}

/** Removes every generated block (also hand-duplicated ones). */
function stripBlock(src: string): string {
  const lines = src.split('\n');
  for (;;) {
    const start = lines.findIndex((l) => l.trim() === BEGIN);
    const end = lines.findIndex((l, i) => i > start && l.trim() === END);
    if (start < 0 || end < 0) return lines.join('\n');
    lines.splice(start, end - start + 1);
  }
}

/** Index of the line that opens `<name> {` in [from, to), or -1. */
function findOpen(lines: string[], name: string, from = 0, to = lines.length): number {
  const re = new RegExp(`^\\s*${name}\\s*\\{`);
  for (let i = from; i < to; i++) if (re.test(lines[i])) return i;
  return -1;
}

/** Index of the line holding the `}` that closes the block opened on line `open` (or the last line). */
function findClose(lines: string[], open: number): number {
  let depth = 0;
  for (let i = open; i < lines.length; i++) {
    const code = lines[i].replace(/\/\/.*$/, '');
    for (const ch of code) {
      if (ch === '{') depth++;
      else if (ch === '}' && --depth === 0) return i;
    }
  }
  return lines.length - 1;
}

const isComment = (line: string) => /^\s*(\/\/|\/\*|\*)/.test(line);

function indentOf(line: string): string {
  return /^\s*/.exec(line)![0];
}

/**
 * Adds the JitPack repo to allprojects.repositories. Idempotent. No-op only when an uncommented
 * jitpack.io line already sits inside allprojects.repositories (buildscript repos do not count:
 * they resolve Gradle plugins, not the app's dependencies).
 */
export function addJitpackRepo(src: string): string {
  const clean = stripBlock(src);
  const repoLine = `maven { url '${JITPACK_URL}' }`;
  const lines = clean.split('\n');
  const all = findOpen(lines, 'allprojects');
  const allEnd = all >= 0 ? findClose(lines, all) : -1;
  const repos = all >= 0 ? findOpen(lines, 'repositories', all + 1, allEnd) : -1;
  if (repos >= 0) {
    const reposEnd = findClose(lines, repos);
    const declared = lines.slice(repos, reposEnd + 1).some((l) => !isComment(l) && /jitpack\.io/.test(l));
    if (declared) return clean;
    const outer = indentOf(lines[repos]);
    const next = lines[repos + 1] ?? '';
    const inner = next.trim() && indentOf(next).length > outer.length ? indentOf(next) : outer + '    ';
    lines.splice(repos + 1, 0, ...block(inner, [repoLine]));
    return lines.join('\n');
  }
  const tail = clean.endsWith('\n') ? '' : '\n';
  return clean + tail + block('', ['allprojects {', '  repositories {', `    ${repoLine}`, '  }', '}']).join('\n') + '\n';
}

/** Adds the core dependency to the app's top-level dependencies block. Idempotent. */
export function addCoreDependency(src: string): string {
  const clean = stripBlock(src);
  const lines = clean.split('\n');
  const deps = lines.findIndex((l) => /^dependencies\s*\{/.test(l));
  const body = [
    `if (findProject(':fastlink-speedtest-core') == null) {`,
    `    implementation "${CORE_COORDINATE}:\${findProperty('${VERSION_PROPERTY}') ?: '${DEFAULT_CORE_VERSION}'}"`,
    `}`,
  ];
  if (deps >= 0) {
    lines.splice(deps + 1, 0, ...block('    ', body));
    return lines.join('\n');
  }
  const tail = clean.endsWith('\n') ? '' : '\n';
  return clean + tail + block('', ['dependencies {', ...body.map((l) => '    ' + l), '}']).join('\n') + '\n';
}

type PropItem = { type: 'property'; key: string; value: string } | { type: string; [k: string]: unknown };

export function setVersionProperty(items: PropItem[], coreVersion: string): PropItem[] {
  const rest = items.filter((i) => !(i.type === 'property' && (i as { key: string }).key === VERSION_PROPERTY));
  return [...rest, { type: 'property', key: VERSION_PROPERTY, value: coreVersion }];
}

function assertGroovy(language: string): void {
  if (language !== 'groovy') {
    throw new Error(`fastlink-speedtest-expo: only Groovy build.gradle is supported (found ${language}).`);
  }
}

const withFastlinkSpeedTest: ConfigPlugin<FastlinkSpeedTestPluginProps | void> = (config, props) => {
  const { coreVersion } = validateProps(props);

  config = AndroidConfig.Permissions.withPermissions(config, PERMISSIONS);

  config = withProjectBuildGradle(config, (c) => {
    assertGroovy(c.modResults.language);
    c.modResults.contents = addJitpackRepo(c.modResults.contents);
    return c;
  });

  config = withAppBuildGradle(config, (c) => {
    assertGroovy(c.modResults.language);
    c.modResults.contents = addCoreDependency(c.modResults.contents);
    return c;
  });

  config = withGradleProperties(config, (c) => {
    c.modResults = setVersionProperty(c.modResults as PropItem[], coreVersion) as typeof c.modResults;
    return c;
  });

  return config;
};

export default createRunOncePlugin(withFastlinkSpeedTest, 'fastlink-speedtest-expo', '1.0.0');
