import type { CreateDropResponse, DropTtl, UploadedFileDto } from '../types';
import { API_BASE_URL, ApiError, apiRequest, getWorkspaceId } from './client';

export async function downloadArtifact(id: number, fallbackName: string): Promise<void> {
  const response = await fetch(`${API_BASE_URL}/api/artifacts/${id}/download`, {
    headers: {
      'X-Workspace-Id': getWorkspaceId(),
    },
  });
  if (!response.ok) {
    throw new ApiError(response.status, `Download failed (${response.status})`);
  }
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fallbackName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function promoteArtifact(id: number): Promise<UploadedFileDto> {
  return apiRequest<UploadedFileDto>(`/api/artifacts/${id}/promote`, {
    method: 'POST',
    headers: { 'Idempotency-Key': crypto.randomUUID() },
  });
}

export function shareArtifactAsDrop(
  id: number,
  options?: { passphrase?: string; ttl?: DropTtl },
): Promise<CreateDropResponse> {
  return apiRequest<CreateDropResponse>(`/api/artifacts/${id}/drop`, {
    method: 'POST',
    body: JSON.stringify({
      passphrase: options?.passphrase || undefined,
      ttl: options?.ttl ?? '24h',
    }),
  });
}
