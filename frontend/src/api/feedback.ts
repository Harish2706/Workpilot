import { apiRequest } from './client';

export interface SubmitFeedbackPayload {
  rating?: number | null;
  message: string;
  pageUrl?: string;
  website?: string;
}

export function submitFeedback(payload: SubmitFeedbackPayload): Promise<{ status: string }> {
  return apiRequest<{ status: string }>('/api/feedback', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}
