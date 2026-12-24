import type { ToolDescriptor } from '../types';
import { apiRequest } from './client';

export function listTools(): Promise<ToolDescriptor[]> {
  return apiRequest<ToolDescriptor[]>('/api/tools');
}
