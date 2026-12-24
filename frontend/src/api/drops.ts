import type {
  CreateDropPayload,
  CreateDropResponse,
  DropMetaResponse,
  RetrieveDropResponse,
  UploadedFileDto,
} from '../types';
import { API_BASE_URL, ApiError, apiRequest, getWorkspaceId } from './client';

export function createDrop(payload: CreateDropPayload): Promise<CreateDropResponse> {
  return apiRequest<CreateDropResponse>('/api/drops', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function createFileDrop(
  file: File,
  options: { title?: string; passphrase?: string; ttl: string },
): Promise<CreateDropResponse> {
  const form = new FormData();
  form.append('file', file);
  if (options.title) form.append('title', options.title);
  if (options.passphrase) form.append('passphrase', options.passphrase);
  form.append('ttl', options.ttl);
  return apiRequest<CreateDropResponse>('/api/drops/file', {
    method: 'POST',
    body: form,
  });
}

export function getDropMeta(code: string): Promise<DropMetaResponse> {
  return apiRequest<DropMetaResponse>(`/api/drops/${encodeURIComponent(code.trim())}`);
}

export function retrieveDrop(code: string, passphrase?: string): Promise<RetrieveDropResponse> {
  return apiRequest<RetrieveDropResponse>('/api/drops/retrieve', {
    method: 'POST',
    body: JSON.stringify({ code: code.trim(), passphrase: passphrase || undefined }),
  });
}

export async function downloadDrop(
  code: string,
  fallbackName: string,
  options?: { passphrase?: string; actionToken?: string },
): Promise<{ sha256: string | null }> {
  const response = await fetch(`${API_BASE_URL}/api/drops/download`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-Workspace-Id': getWorkspaceId(),
    },
    body: JSON.stringify({
      code: code.trim(),
      passphrase: options?.passphrase || undefined,
      actionToken: options?.actionToken || undefined,
    }),
  });
  if (!response.ok) {
    let message = `Download failed (${response.status})`;
    try {
      const body = (await response.json()) as { message?: string };
      if (body.message) message = body.message;
    } catch {
      // keep fallback
    }
    throw new ApiError(response.status, message);
  }
  const sha256 = response.headers.get('X-Content-SHA256');
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fallbackName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  return { sha256 };
}

export function promoteDropToWorkspace(
  code: string,
  options?: { passphrase?: string; actionToken?: string },
): Promise<UploadedFileDto> {
  return apiRequest<UploadedFileDto>('/api/drops/promote', {
    method: 'POST',
    body: JSON.stringify({
      code: code.trim(),
      passphrase: options?.passphrase || undefined,
      actionToken: options?.actionToken || undefined,
    }),
  });
}
