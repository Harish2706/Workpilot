import type { FileAnalyzeResponse, UploadedFileDto } from '../types';
import { API_BASE_URL, ApiError, apiRequest, getWorkspaceId } from './client';

export function listFiles(): Promise<UploadedFileDto[]> {
  return apiRequest<UploadedFileDto[]>('/api/files');
}

export function uploadFiles(files: File[]): Promise<UploadedFileDto[]> {
  const form = new FormData();
  for (const file of files) {
    form.append('files', file);
  }
  return apiRequest<UploadedFileDto[]>('/api/files/upload', {
    method: 'POST',
    body: form,
  });
}

export async function downloadFile(id: number, fallbackName: string): Promise<void> {
  const response = await fetch(`${API_BASE_URL}/api/files/${id}/download`, {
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

export function deleteFile(id: number): Promise<void> {
  return apiRequest<void>(`/api/files/${id}`, { method: 'DELETE' });
}

export function analyzeFiles(fileIds: number[]): Promise<FileAnalyzeResponse> {
  return apiRequest<FileAnalyzeResponse>('/api/files/analyze', {
    method: 'POST',
    body: JSON.stringify({ fileIds }),
  });
}
