#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

# Auto-select Java 17 LTS on macOS if JAVA_HOME is unset (prevents JDK 25 bytecode mismatches)
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JDK17="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
  if [ -n "$JDK17" ]; then
    export JAVA_HOME="$JDK17"
  fi
fi

# Ensure user-space Node/pnpm are discoverable if installed in ~/.local/node
if [ -d "$HOME/.local/node/bin" ]; then
  export PATH="$HOME/.local/node/bin:$PATH"
fi

echo "==> Gate 1: Line ending hygiene (LF for .sh/gradlew, CRLF for .bat/gradlew.bat)"
python3 - <<'PY'
import pathlib, sys
root = pathlib.Path(".")
errors = []
for f in [*root.glob("*.sh"), root / "gradlew"]:
    if f.exists() and b"\r" in f.read_bytes():
        errors.append(f"CR byte found in LF file: {f}")
for f in [*root.glob("*.bat"), root / "gradlew.bat"]:
    if f.exists():
        raw = f.read_bytes()
        if b"\n" in raw.replace(b"\r\n", b""):
            errors.append(f"Bare LF found in CRLF file: {f}")
if errors:
    print("\n".join(errors), file=sys.stderr)
    sys.exit(1)
print("Line endings verified cleanly.")
PY

echo "==> Gate 2: Backend Gradle check (ktlint, ArchUnit, unit & gRPC/GraphQL integration tests)"
./gradlew check --no-daemon

echo "==> Gate 3: Frontend audit, codegen, svelte-check, ESLint 10, Prettier, Vitest & Vite build"
cd "$ROOT_DIR/apps/web"
pnpm install --frozen-lockfile
pnpm audit --prod --audit-level=high
pnpm audit --audit-level=critical
pnpm codegen
pnpm check
pnpm lint
pnpm test
pnpm build

echo "ALL VERIFICATION GATES PASSED."
