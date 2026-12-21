import type { Booking } from './types';

const STORAGE_KEY = 'labslot.sessionBookings.v1';

export function loadSessionBookings(): Booking[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      return [];
    }
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) {
      return [];
    }
    return parsed.filter(isBooking);
  } catch {
    return [];
  }
}

export function saveSessionBookings(bookings: Booking[]): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(bookings));
  } catch {
    // Ignore storage quota or private-browsing failures.
  }
}

function isBooking(value: unknown): value is Booking {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    typeof candidate.id === 'number' &&
    typeof candidate.facilityId === 'number' &&
    typeof candidate.userEmail === 'string' &&
    typeof candidate.startTime === 'string' &&
    typeof candidate.endTime === 'string' &&
    (candidate.status === 'CONFIRMED' || candidate.status === 'CANCELLED')
  );
}
