import type { CreditRole } from '$lib/types';

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function formatSpeed(bytesPerSecond: number): string {
  if (!Number.isFinite(bytesPerSecond) || bytesPerSecond <= 0) return '0 KB/s';
  return `${formatBytes(bytesPerSecond)}/s`;
}

export function formatEta(remainingBytes: number, bytesPerSecond: number): string {
  if (!Number.isFinite(bytesPerSecond) || bytesPerSecond <= 0 || remainingBytes <= 0) return '< 1s';
  const sec = Math.ceil(remainingBytes / bytesPerSecond);
  if (sec < 60) return `${sec}s left`;
  const min = Math.floor(sec / 60);
  return `${min}m ${sec % 60}s left`;
}

export function formatRoleShort(role: CreditRole): string {
  switch (role) {
    case 'DIRECTOR':
      return 'DIR';
    case 'WRITER':
      return 'WRI';
    case 'PRODUCER':
      return 'PRD';
    case 'CINEMATOGRAPHER':
      return 'DOP';
    case 'ACTOR':
      return 'CAST';
  }
}

export function formatRoleLabel(role: CreditRole): string {
  switch (role) {
    case 'DIRECTOR':
      return 'Director';
    case 'WRITER':
      return 'Writer';
    case 'PRODUCER':
      return 'Producer';
    case 'CINEMATOGRAPHER':
      return 'Cinematographer';
    case 'ACTOR':
      return 'Actor';
  }
}

export function formatShortName(fullName: string): string {
  const parts = fullName.trim().split(/\s+/);
  if (parts.length <= 1) return fullName;
  return `${parts[0][0]}. ${parts[parts.length - 1]}`;
}
