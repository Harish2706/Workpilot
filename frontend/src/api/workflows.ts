import type { ExecutionStatusResponse, HistoryItem, PlanResponse } from '../types';
import { apiRequest } from './client';

export function planWorkflow(prompt: string, fileIds: number[]): Promise<PlanResponse> {
  return apiRequest<PlanResponse>('/api/workflows/plan', {
    method: 'POST',
    body: JSON.stringify({ prompt, fileIds }),
  });
}

export function executeWorkflow(workflowId: number): Promise<ExecutionStatusResponse> {
  return apiRequest<ExecutionStatusResponse>(`/api/workflows/${workflowId}/execute`, {
    method: 'POST',
    headers: { 'Idempotency-Key': crypto.randomUUID() },
  });
}

export function runManualTool(
  toolName: string,
  fileIds: number[],
  params: Record<string, unknown>,
): Promise<ExecutionStatusResponse> {
  return apiRequest<ExecutionStatusResponse>('/api/workflows/manual', {
    method: 'POST',
    headers: { 'Idempotency-Key': crypto.randomUUID() },
    body: JSON.stringify({ toolName, fileIds, params }),
  });
}

export function getWorkflowStatus(workflowId: number): Promise<ExecutionStatusResponse> {
  return apiRequest<ExecutionStatusResponse>(`/api/workflows/${workflowId}/status`);
}

export function cancelWorkflow(workflowId: number): Promise<ExecutionStatusResponse> {
  return apiRequest<ExecutionStatusResponse>(`/api/workflows/${workflowId}/cancel`, {
    method: 'POST',
  });
}

export function resumeWorkflow(workflowId: number): Promise<ExecutionStatusResponse> {
  return apiRequest<ExecutionStatusResponse>(`/api/workflows/${workflowId}/resume`, {
    method: 'POST',
  });
}

export function approveWorkflow(workflowId: number): Promise<{ approvalId: number; workflowId: number; decision: string; decidedAt: string }> {
  return apiRequest(`/api/workflows/${workflowId}/approve`, {
    method: 'POST',
  });
}

export function listHistory(): Promise<HistoryItem[]> {
  return apiRequest<HistoryItem[]>('/api/history');
}

export function deleteHistory(workflowId: number): Promise<void> {
  return apiRequest<void>(`/api/history/${workflowId}`, { method: 'DELETE' });
}
