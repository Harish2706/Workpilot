import type { ApiErrorBody, Booking, CreateBookingPayload, Facility } from './types';

export const API_BASE_URL = (
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080'
).replace(/\/+$/, '');

const REQUEST_TIMEOUT_MS = 75_000;

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const controller = new AbortController();
  const timeoutId = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);

  try {
    const response = await fetch(`${API_BASE_URL}${path}`, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init?.body ? { 'Content-Type': 'application/json' } : {}),
        ...init?.headers,
      },
      signal: controller.signal,
    });

    if (!response.ok) {
      let message = `Request failed (${response.status})`;
      try {
        const body = (await response.json()) as Partial<ApiErrorBody>;
        if (typeof body.message === 'string' && body.message.trim().length > 0) {
          message = body.message;
        }
      } catch {
        // Non-JSON error body; keep status-based fallback message.
      }
      throw new ApiError(response.status, message);
    }

    return (await response.json()) as T;
  } catch (error) {
    if (error instanceof ApiError) {
      throw error;
    }
    if (error instanceof DOMException && error.name === 'AbortError') {
      throw new ApiError(
        0,
        'The server is taking too long to respond (it may be waking up). Please try again in a moment.',
      );
    }
    throw new ApiError(
      0,
      'Unable to reach the LabSlot server. Make sure the backend is running and CORS allows this origin.',
    );
  } finally {
    window.clearTimeout(timeoutId);
  }
}

export function fetchFacilities(): Promise<Facility[]> {
  return requestJson<Facility[]>('/api/facilities');
}

export function createBooking(payload: CreateBookingPayload): Promise<Booking> {
  return requestJson<Booking>('/api/bookings', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function cancelBooking(id: number): Promise<Booking> {
  return requestJson<Booking>(`/api/bookings/${id}`, {
    method: 'DELETE',
  });
}
