export interface UploadedFileDto {
  id: number;
  originalName: string;
  detectedMime: string;
  fileExtension: string;
  sizeBytes: number;
  status: string;
  metadata: Record<string, unknown>;
  expiresAt: string;
  createdAt: string;
  privacyWarnings?: string[];
}

export interface ToolParamSpec {
  name: string;
  type: string;
  label: string;
  required: boolean;
  defaultValue: unknown;
  description: string;
}

export interface ToolDescriptor {
  name: string;
  category: 'PDF' | 'CONVERT' | 'DATA' | 'ARCHIVE' | string;
  label: string;
  description: string;
  acceptedExtensions: string[];
  acceptedMimeTypes: string[];
  outputMimeTypes: string[];
  minInputs: number;
  maxInputs: number;
  parameters: ToolParamSpec[];
  outputDescription: string;
  popularityRank?: number;
}

export interface AssertionSpec {
  metric: string;
  op: string;
  target: number;
  fallbackTool?: string | null;
  fallbackParams?: Record<string, unknown> | null;
  description?: string | null;
}

export interface RationaleEntry {
  nodeId: string;
  tool: string;
  reason: string;
}

export interface SlotMeta {
  name: string;
  status: 'explicit' | 'inferred' | 'missing' | string;
  value: string;
  reason: string;
}

export interface BudgetEstimate {
  estimatedPeakMb: number;
  budgetLimitMb: number;
  estimatedDurationMs: number;
  riskTier: 'LOW' | 'MEDIUM' | 'HIGH' | string;
  withinBudget: boolean;
  advice: string;
}

export interface PlanNode {
  id: string;
  tool: string;
  label: string;
  dependsOn: string[];
  inputRefs: string[];
  params: Record<string, unknown>;
  retry?: { maxAttempts: number; backoffMs: number };
  timeoutSeconds?: number;
  onFailure?: string;
  assertions?: AssertionSpec[];
}

export interface MissingParam {
  nodeId: string;
  param: string;
  label: string;
  type: string;
  hint: string;
}

export interface WorkflowPlan {
  schemaVersion: string;
  title: string;
  plannerSource: string;
  requiresApproval: boolean;
  inputs: { ref: string; role: string }[];
  nodes: PlanNode[];
  finalOutputs: string[];
  confidence?: number;
  missingParams?: MissingParam[];
  rationale?: RationaleEntry[];
  slots?: SlotMeta[];
}

export type WorkflowStatus =
  | 'CREATED'
  | 'PLANNING'
  | 'WAITING_FOR_APPROVAL'
  | 'QUEUED'
  | 'RUNNING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED';

export type StepStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'SKIPPED';

export interface PlanResponse {
  workflowId: number;
  status: WorkflowStatus;
  plan: WorkflowPlan;
  budget?: BudgetEstimate | null;
}

export interface FileInsightDto {
  fileId: number;
  fileName: string;
  extension: string;
  signals: Record<string, unknown>;
  advisories: string[];
}

export interface FileAnalyzeResponse {
  files: FileInsightDto[];
  crossFileAdvisories: string[];
}

export interface ArtifactDto {
  id: number;
  executionId: number;
  stepNodeId: string;
  fileName: string;
  mimeType: string;
  sizeBytes: number;
  isFinal: boolean;
  validationStatus: string;
  validation: Record<string, unknown>;
  expiresAt: string;
  createdAt: string;
  privacyWarnings?: string[];
}

export interface StepStatusView {
  nodeId: string;
  stepOrder: number;
  toolName: string;
  label: string;
  status: StepStatus;
  attemptCount: number;
  maxAttempts: number;
  startedAt: string | null;
  finishedAt: string | null;
  errorMessage: string | null;
  output: Record<string, unknown> | null;
  validation: unknown;
}

export interface EventView {
  stepNodeId: string | null;
  level: string;
  eventType: string;
  message: string;
  createdAt: string;
}

export interface ExecutionStatusResponse {
  workflowId: number;
  executionId: number | null;
  title: string;
  status: WorkflowStatus;
  startedAt: string | null;
  finishedAt: string | null;
  durationMs: number | null;
  errorMessage: string | null;
  steps: StepStatusView[];
  events: EventView[];
  artifacts: ArtifactDto[];
}

export interface HistoryItem {
  workflowId: number;
  title: string;
  promptText: string;
  status: WorkflowStatus;
  latestExecutionId: number | null;
  durationMs: number | null;
  artifactCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  error: string;
  message: string;
}

export type DropFormat = 'txt' | 'md' | 'json' | 'csv';
export type DropTtl = '15m' | '15m-burn' | '1h' | '24h' | '7d' | 'burn';

export interface CreateDropPayload {
  content: string;
  title?: string;
  format: DropFormat;
  passphrase?: string;
  ttl: DropTtl;
}

export type DropKind = 'TEXT' | 'FILE';

export interface CreateDropResponse {
  code: string;
  sharePath: string;
  title: string | null;
  filename: string;
  format: string;
  dropKind: DropKind;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  encrypted: boolean;
  burnAfterRead: boolean;
  maxReads: number | null;
  expiresAt: string;
  createdAt: string;
  privacyWarnings?: string[];
}

export interface DropMetaResponse {
  code: string;
  title: string | null;
  filename: string;
  format: string;
  dropKind: DropKind;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  encrypted: boolean;
  burnAfterRead: boolean;
  remainingReads: number | null;
  expiresAt: string;
  createdAt: string;
  privacyWarnings?: string[];
}

export interface RetrieveDropResponse {
  code: string;
  title: string | null;
  filename: string;
  format: string;
  dropKind: DropKind;
  mimeType: string;
  content: string;
  sizeBytes: number;
  sha256: string;
  encrypted: boolean;
  burnAfterRead: boolean;
  remainingReads: number | null;
  expiresAt: string;
  actionToken: string;
}
