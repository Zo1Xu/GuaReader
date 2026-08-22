import * as vscode from 'vscode';
import {
  CommentKind,
  resolveThemeCommentStyle,
  ThemeCommentStyle,
  ThemeTokenColorRule,
} from './core/commentPresentation';

interface ThemeContribution {
  readonly id?: string;
  readonly label?: string;
  readonly path?: string;
}

interface LoadedTheme {
  readonly tokenColors: readonly ThemeTokenColorRule[];
  readonly semanticTokenColors: Record<string, unknown>;
}

/** Loads the active VS Code theme and exposes its effective comment token style. */
export class CommentThemeStyleProvider implements vscode.Disposable {
  private readonly disposables: vscode.Disposable[] = [];
  private readonly cache = new Map<string, ThemeCommentStyle | undefined>();
  private theme: LoadedTheme | undefined;
  private generation = 0;
  private disposed = false;

  constructor(private readonly onDidLoad: () => void) {
    this.disposables.push(
      vscode.window.onDidChangeActiveColorTheme(() => void this.reload()),
      vscode.workspace.onDidChangeConfiguration((event) => {
        if (event.affectsConfiguration('workbench.colorTheme')
          || event.affectsConfiguration('editor.tokenColorCustomizations')
          || event.affectsConfiguration('editor.semanticTokenColorCustomizations')) {
          void this.reload();
        }
      }),
    );
    void this.reload();
  }

  style(languageId: string, kind: CommentKind): ThemeCommentStyle | undefined {
    if (!this.theme) {
      return undefined;
    }
    const key = `${languageId}:${kind}`;
    if (!this.cache.has(key)) {
      this.cache.set(key, resolveThemeCommentStyle(
        this.theme.tokenColors,
        this.theme.semanticTokenColors,
        languageId,
        kind,
      ));
    }
    return this.cache.get(key);
  }

  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    this.generation += 1;
    for (const disposable of this.disposables) {
      disposable.dispose();
    }
    this.cache.clear();
    this.theme = undefined;
  }

  private async reload(): Promise<void> {
    const currentGeneration = ++this.generation;
    this.cache.clear();
    this.theme = undefined;
    const selected = selectedTheme();
    try {
      const loaded = selected
        ? await loadTheme(selected.uri, new Set<string>())
        : emptyTheme();
      if (!this.disposed && currentGeneration === this.generation) {
        this.theme = applyUserCustomizations(loaded);
        this.onDidLoad();
      }
    } catch {
      if (!this.disposed && currentGeneration === this.generation) {
        this.theme = applyUserCustomizations(emptyTheme());
        this.onDidLoad();
      }
    }
  }
}

function selectedTheme(): { uri: vscode.Uri } | undefined {
  const configured = vscode.workspace.getConfiguration('workbench').get<string>('colorTheme', '').trim();
  if (!configured) {
    return undefined;
  }
  const target = configured.toLowerCase();
  for (const extension of vscode.extensions.all) {
    const contributes = recordValue(extension.packageJSON)?.contributes;
    const themes = recordValue(contributes)?.themes;
    if (!Array.isArray(themes)) {
      continue;
    }
    for (const value of themes) {
      const contribution = recordValue(value) as ThemeContribution | undefined;
      const path = contribution?.path;
      if (!path) {
        continue;
      }
      if (contribution.id?.toLowerCase() === target || contribution.label?.toLowerCase() === target) {
        return { uri: vscode.Uri.joinPath(extension.extensionUri, path) };
      }
    }
  }
  return undefined;
}

async function loadTheme(uri: vscode.Uri, visited: Set<string>): Promise<LoadedTheme> {
  const key = uri.toString();
  if (visited.has(key)) {
    return emptyTheme();
  }
  visited.add(key);
  const bytes = await vscode.workspace.fs.readFile(uri);
  const parsed = recordValue(parseJsonc(new TextDecoder().decode(bytes)));
  if (!parsed) {
    return emptyTheme();
  }
  const include = typeof parsed.include === 'string'
    ? await loadTheme(vscode.Uri.joinPath(uri, '..', parsed.include), visited)
    : emptyTheme();
  const ownTokenColors = Array.isArray(parsed.tokenColors)
    ? parsed.tokenColors.filter((rule): rule is ThemeTokenColorRule => recordValue(rule) !== undefined)
    : [];
  const ownSemantic = recordValue(parsed.semanticTokenColors) ?? {};
  return {
    tokenColors: [...include.tokenColors, ...ownTokenColors],
    semanticTokenColors: { ...include.semanticTokenColors, ...ownSemantic },
  };
}

function emptyTheme(): LoadedTheme {
  return { tokenColors: [], semanticTokenColors: {} };
}

function applyUserCustomizations(theme: LoadedTheme): LoadedTheme {
  const themeName = vscode.workspace.getConfiguration('workbench').get<string>('colorTheme', '').trim();
  const tokenConfiguration = recordValue(
    vscode.workspace.getConfiguration('editor').get<unknown>('tokenColorCustomizations'),
  );
  const semanticConfiguration = recordValue(
    vscode.workspace.getConfiguration('editor').get<unknown>('semanticTokenColorCustomizations'),
  );
  const tokenColors = [...theme.tokenColors];
  for (const layer of customizationLayers(tokenConfiguration, themeName)) {
    if (typeof layer.comments === 'string') {
      tokenColors.push({ scope: 'comment', settings: { foreground: layer.comments } });
    }
    if (Array.isArray(layer.textMateRules)) {
      tokenColors.push(...layer.textMateRules.filter(
        (rule): rule is ThemeTokenColorRule => recordValue(rule) !== undefined,
      ));
    }
  }
  const semanticTokenColors = { ...theme.semanticTokenColors };
  for (const layer of customizationLayers(semanticConfiguration, themeName)) {
    Object.assign(semanticTokenColors, recordValue(layer.rules) ?? {});
  }
  return { tokenColors, semanticTokenColors };
}

function customizationLayers(
  configuration: Record<string, unknown> | undefined,
  themeName: string,
): readonly Record<string, unknown>[] {
  if (!configuration) {
    return [];
  }
  const scoped = themeName ? recordValue(configuration[`[${themeName}]`]) : undefined;
  return scoped ? [configuration, scoped] : [configuration];
}

function parseJsonc(value: string): unknown {
  return JSON.parse(removeTrailingCommas(removeJsonComments(value)));
}

function removeJsonComments(value: string): string {
  let result = '';
  let inString = false;
  let escaped = false;
  for (let index = 0; index < value.length; index += 1) {
    const current = value[index];
    const next = value[index + 1];
    if (inString) {
      result += current;
      if (escaped) {
        escaped = false;
      } else if (current === '\\') {
        escaped = true;
      } else if (current === '"') {
        inString = false;
      }
      continue;
    }
    if (current === '"') {
      inString = true;
      result += current;
      continue;
    }
    if (current === '/' && next === '/') {
      while (index < value.length && value[index] !== '\n') {
        index += 1;
      }
      result += '\n';
      continue;
    }
    if (current === '/' && next === '*') {
      index += 2;
      while (index < value.length && !(value[index] === '*' && value[index + 1] === '/')) {
        result += value[index] === '\n' ? '\n' : ' ';
        index += 1;
      }
      index += 1;
      continue;
    }
    result += current;
  }
  return result;
}

function removeTrailingCommas(value: string): string {
  let result = '';
  let inString = false;
  let escaped = false;
  for (let index = 0; index < value.length; index += 1) {
    const current = value[index];
    if (inString) {
      result += current;
      if (escaped) {
        escaped = false;
      } else if (current === '\\') {
        escaped = true;
      } else if (current === '"') {
        inString = false;
      }
      continue;
    }
    if (current === '"') {
      inString = true;
      result += current;
      continue;
    }
    if (current === ',') {
      let lookahead = index + 1;
      while (lookahead < value.length && /\s/.test(value[lookahead])) {
        lookahead += 1;
      }
      if (value[lookahead] === '}' || value[lookahead] === ']') {
        continue;
      }
    }
    result += current;
  }
  return result;
}

function recordValue(value: unknown): Record<string, unknown> | undefined {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown>
    : undefined;
}
