import { apiRequest } from './client';

export interface FormFactMatch {
  value: string;
  confidence: 'EXACT' | 'SUGGESTED' | 'MISSING';
  sourceSnippet: string;
}

export interface FormExtractResponse {
  facts: Record<string, FormFactMatch>;
  charactersRead: number;
  filesProcessed: string[];
}

export interface FormQuestionInput {
  id: string;
  label: string;
  entryKey?: string | null;
  isCheckbox: boolean;
  datePart?: 'year' | 'month' | 'day' | null;
}

export interface FormSuggestionItem {
  id: string;
  label: string;
  entryKey: string | null;
  value: string;
  confidence: 'EXACT' | 'SUGGESTED' | 'MISSING';
  sourceSnippet: string;
  isCheckbox: boolean;
  datePart: 'year' | 'month' | 'day' | null;
}

export interface FormMatchResponse {
  suggestions: FormSuggestionItem[];
  aiHookInvoked: boolean;
  providerNote: string;
}

export function extractFormFacts(
  fileIds: number[],
  sourceText?: string,
): Promise<FormExtractResponse> {
  return apiRequest<FormExtractResponse>('/api/form-agent/extract', {
    method: 'POST',
    body: JSON.stringify({ fileIds, sourceText: sourceText?.trim() || undefined }),
  });
}

export interface PublicFormField {
  id: string;
  label: string;
  type: string;
  required: boolean;
  options: string[];
  entryKey: string | null;
  isCheckbox: boolean;
}

export interface ParsedPublicFormResponse {
  title: string;
  fields: PublicFormField[];
}

export function parsePublicGoogleForm(url: string): Promise<ParsedPublicFormResponse> {
  return apiRequest<ParsedPublicFormResponse>('/api/forms/parse-public', {
    method: 'POST',
    body: JSON.stringify({ url }),
  });
}

export function matchFormQuestions(
  fileIds: number[],
  questions: FormQuestionInput[],
  useAiHook = false,
  sourceText?: string,
): Promise<FormMatchResponse> {
  return apiRequest<FormMatchResponse>('/api/form-agent/match', {
    method: 'POST',
    body: JSON.stringify({
      fileIds,
      sourceText: sourceText?.trim() || undefined,
      questions,
      useAiHook,
    }),
  });
}
