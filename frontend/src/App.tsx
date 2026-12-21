import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { API_BASE_URL, ApiError, cancelBooking, createBooking, fetchFacilities } from './api';
import { loadSessionBookings, saveSessionBookings } from './storage';
import type { Booking, Facility } from './types';

function getDefaultDate(): string {
  const tomorrow = new Date();
  tomorrow.setDate(tomorrow.getDate() + 1);
  const year = tomorrow.getFullYear();
  const month = String(tomorrow.getMonth() + 1).padStart(2, '0');
  const day = String(tomorrow.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

function toUtcIso(date: string, time: string): string | null {
  if (!date || !time) {
    return null;
  }
  const parsed = new Date(`${date}T${time}`);
  if (Number.isNaN(parsed.getTime())) {
    return null;
  }
  return parsed.toISOString();
}

function formatLocalRange(startIso: string, endIso: string): string {
  const start = new Date(startIso);
  const end = new Date(endIso);
  const datePart = start.toLocaleDateString(undefined, {
    weekday: 'short',
    year: 'numeric',
    month: 'short',
    day: 'numeric',
  });
  const startTime = start.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' });
  const endTime = end.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' });
  return `${datePart} · ${startTime} – ${endTime}`;
}

const FACILITY_BADGE_STYLES: Record<Facility['type'], string> = {
  LAB: 'bg-indigo-50 text-indigo-700 ring-indigo-200',
  ROOM: 'bg-emerald-50 text-emerald-700 ring-emerald-200',
  SEAT: 'bg-amber-50 text-amber-700 ring-amber-200',
};

export default function App() {
  const [facilities, setFacilities] = useState<Facility[]>([]);
  const [facilitiesLoading, setFacilitiesLoading] = useState(true);
  const [facilitiesSlowLoad, setFacilitiesSlowLoad] = useState(false);
  const [facilitiesError, setFacilitiesError] = useState<string | null>(null);
  const [selectedFacilityId, setSelectedFacilityId] = useState<number | null>(null);

  const [email, setEmail] = useState('');
  const [date, setDate] = useState(getDefaultDate);
  const [startTime, setStartTime] = useState('10:00');
  const [endTime, setEndTime] = useState('11:00');
  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [formSuccess, setFormSuccess] = useState<string | null>(null);

  const [bookings, setBookings] = useState<Booking[]>(() => loadSessionBookings());
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [cancelError, setCancelError] = useState<string | null>(null);

  const browserTimeZone = useMemo(
    () => Intl.DateTimeFormat().resolvedOptions().timeZone || 'Local Time',
    [],
  );

  const loadFacilities = useCallback(async () => {
    setFacilitiesLoading(true);
    setFacilitiesError(null);
    try {
      const data = await fetchFacilities();
      setFacilities(data);
      setSelectedFacilityId((current) => {
        if (current !== null && data.some((f) => f.id === current)) {
          return current;
        }
        return data.length > 0 ? data[0].id : null;
      });
    } catch (error) {
      setFacilitiesError(error instanceof Error ? error.message : 'Failed to load facilities.');
    } finally {
      setFacilitiesLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadFacilities();
  }, [loadFacilities]);

  useEffect(() => {
    if (!facilitiesLoading) {
      setFacilitiesSlowLoad(false);
      return;
    }
    const timer = window.setTimeout(() => setFacilitiesSlowLoad(true), 3000);
    return () => window.clearTimeout(timer);
  }, [facilitiesLoading]);

  useEffect(() => {
    saveSessionBookings(bookings);
  }, [bookings]);

  const facilityMap = useMemo(() => {
    const map = new Map<number, Facility>();
    for (const facility of facilities) {
      map.set(facility.id, facility);
    }
    return map;
  }, [facilities]);

  const selectedFacility = selectedFacilityId !== null ? facilityMap.get(selectedFacilityId) : null;
  const startIsoPreview = toUtcIso(date, startTime);
  const endIsoPreview = toUtcIso(date, endTime);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    setFormSuccess(null);

    if (selectedFacilityId === null) {
      setFormError('Please select a facility first.');
      return;
    }

    const startIso = toUtcIso(date, startTime);
    const endIso = toUtcIso(date, endTime);
    if (!startIso || !endIso) {
      setFormError('Please enter a valid date, start time, and end time.');
      return;
    }
    if (new Date(endIso).getTime() <= new Date(startIso).getTime()) {
      setFormError('End time must be after start time.');
      return;
    }

    setSubmitting(true);
    try {
      const created = await createBooking({
        facilityId: selectedFacilityId,
        userEmail: email.trim(),
        startTime: startIso,
        endTime: endIso,
      });
      setBookings((prev) => [created, ...prev]);
      setFormSuccess(
        `Booking #${created.id} confirmed for ${facilityMap.get(created.facilityId)?.name ?? `Facility #${created.facilityId}`}.`,
      );
    } catch (error) {
      if (error instanceof ApiError) {
        setFormError(error.message);
      } else {
        setFormError('Unexpected error while creating booking.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCancel(bookingId: number) {
    setCancelError(null);
    setCancellingId(bookingId);
    try {
      const updated = await cancelBooking(bookingId);
      setBookings((prev) => prev.map((b) => (b.id === updated.id ? updated : b)));
    } catch (error) {
      setCancelError(error instanceof Error ? error.message : 'Failed to cancel booking.');
    } finally {
      setCancellingId(null);
    }
  }

  return (
    <div className="min-h-screen bg-slate-50">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-2 px-6 py-4">
          <div>
            <h1 className="text-xl font-semibold tracking-tight text-slate-900">LabSlot</h1>
            <p className="text-sm text-slate-500">College lab, room &amp; seat reservations</p>
          </div>
          <div className="flex items-center gap-2 text-xs text-slate-500">
            <span className="rounded-full bg-slate-100 px-2.5 py-1 font-medium text-slate-600">
              {browserTimeZone}
            </span>
            <span className="hidden rounded-full bg-slate-100 px-2.5 py-1 font-mono text-slate-600 sm:inline">
              {API_BASE_URL}
            </span>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-5xl space-y-8 px-6 py-8">
        {/* Facility selection */}
        <section>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-base font-semibold text-slate-900">1. Choose a facility</h2>
            <button
              type="button"
              onClick={() => void loadFacilities()}
              disabled={facilitiesLoading}
              className="text-sm font-medium text-slate-600 hover:text-slate-900 disabled:opacity-50"
            >
              {facilitiesLoading ? 'Loading…' : 'Refresh'}
            </button>
          </div>

          {facilitiesError && (
            <div className="rounded-lg border border-red-200 bg-red-50 p-4 text-sm text-red-800">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <p>{facilitiesError}</p>
                <button
                  type="button"
                  onClick={() => void loadFacilities()}
                  className="rounded-md bg-red-700 px-3 py-1.5 text-xs font-medium text-white hover:bg-red-800"
                >
                  Retry
                </button>
              </div>
            </div>
          )}

          {facilitiesLoading && facilities.length === 0 ? (
            <div className="space-y-3">
              <div className="flex items-center gap-2.5 text-sm text-slate-600">
                <span
                  aria-hidden="true"
                  className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-slate-300 border-t-indigo-600"
                />
                <span>
                  {facilitiesSlowLoad
                    ? 'Waking up the server… free-tier cold starts can take 30–60 seconds.'
                    : 'Loading facilities…'}
                </span>
              </div>
              <div className="grid gap-4 sm:grid-cols-2">
                {[0, 1].map((i) => (
                  <div
                    key={i}
                    className="h-24 animate-pulse rounded-xl border border-slate-200 bg-white p-4"
                  >
                    <div className="h-4 w-40 rounded bg-slate-200" />
                    <div className="mt-3 h-3 w-24 rounded bg-slate-100" />
                  </div>
                ))}
              </div>
            </div>
          ) : (
            !facilitiesError &&
            facilities.length === 0 && (
              <p className="rounded-lg border border-slate-200 bg-white p-4 text-sm text-slate-600">
                No facilities available.
              </p>
            )
          )}

          {facilities.length > 0 && (
            <div className="grid gap-4 sm:grid-cols-2">
              {facilities.map((facility) => {
                const isSelected = facility.id === selectedFacilityId;
                return (
                  <button
                    key={facility.id}
                    type="button"
                    onClick={() => {
                      setSelectedFacilityId(facility.id);
                      setFormError(null);
                      setFormSuccess(null);
                    }}
                    className={`rounded-xl border p-4 text-left transition ${
                      isSelected
                        ? 'border-indigo-600 bg-indigo-50/40 ring-2 ring-indigo-600/20'
                        : 'border-slate-200 bg-white hover:border-slate-300'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <span className="font-semibold text-slate-900">{facility.name}</span>
                      <span
                        className={`rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${FACILITY_BADGE_STYLES[facility.type]}`}
                      >
                        {facility.type}
                      </span>
                    </div>
                    <p className="mt-2 text-sm text-slate-600">
                      Capacity: <span className="font-medium text-slate-800">{facility.capacity}</span>{' '}
                      {facility.capacity === 1 ? 'seat' : 'seats'}
                    </p>
                  </button>
                );
              })}
            </div>
          )}
        </section>

        {/* Booking form */}
        <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-xs">
          <h2 className="text-base font-semibold text-slate-900">2. Book a time slot</h2>
          <p className="mt-1 text-sm text-slate-500">
            Selected:{' '}
            <span className="font-medium text-slate-800">
              {selectedFacility ? selectedFacility.name : 'None'}
            </span>
          </p>

          <form onSubmit={(e) => void handleSubmit(e)} className="mt-5 space-y-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <label htmlFor="email" className="block text-sm font-medium text-slate-700">
                  College email
                </label>
                <input
                  id="email"
                  type="email"
                  required
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="alice@college.edu"
                  className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-2xs focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                />
              </div>

              <div>
                <label htmlFor="date" className="block text-sm font-medium text-slate-700">
                  Date ({browserTimeZone})
                </label>
                <input
                  id="date"
                  type="date"
                  required
                  value={date}
                  onChange={(e) => setDate(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-2xs focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="startTime" className="block text-sm font-medium text-slate-700">
                    Start
                  </label>
                  <input
                    id="startTime"
                    type="time"
                    required
                    value={startTime}
                    onChange={(e) => setStartTime(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-2xs focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                  />
                </div>
                <div>
                  <label htmlFor="endTime" className="block text-sm font-medium text-slate-700">
                    End
                  </label>
                  <input
                    id="endTime"
                    type="time"
                    required
                    value={endTime}
                    onChange={(e) => setEndTime(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-2xs focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                  />
                </div>
              </div>
            </div>

            {startIsoPreview && endIsoPreview && (
              <p className="font-mono text-xs text-slate-500">
                Sent as UTC: {startIsoPreview} → {endIsoPreview}
              </p>
            )}

            {formError && (
              <div
                role="alert"
                className="rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800"
              >
                {formError}
              </div>
            )}

            {formSuccess && (
              <div
                role="status"
                className="rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800"
              >
                {formSuccess}
              </div>
            )}

            <button
              type="submit"
              disabled={submitting || selectedFacilityId === null}
              className="inline-flex items-center justify-center rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-2xs transition hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {submitting ? 'Booking…' : 'Create Booking'}
            </button>
          </form>
        </section>

        {/* Session bookings */}
        <section>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-base font-semibold text-slate-900">Your session bookings</h2>
            {bookings.length > 0 && (
              <button
                type="button"
                onClick={() => {
                  setBookings([]);
                  setCancelError(null);
                }}
                className="text-xs font-medium text-slate-500 hover:text-slate-800"
              >
                Clear list
              </button>
            )}
          </div>

          {cancelError && (
            <div
              role="alert"
              className="mb-3 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800"
            >
              {cancelError}
            </div>
          )}

          {bookings.length === 0 ? (
            <p className="rounded-xl border border-dashed border-slate-300 bg-white p-6 text-center text-sm text-slate-500">
              No bookings created in this browser session yet.
            </p>
          ) : (
            <ul className="space-y-3">
              {bookings.map((booking) => {
                const facilityName =
                  facilityMap.get(booking.facilityId)?.name ?? `Facility #${booking.facilityId}`;
                const isCancelled = booking.status === 'CANCELLED';
                return (
                  <li
                    key={booking.id}
                    className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-slate-200 bg-white p-4"
                  >
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-medium text-slate-900">{facilityName}</span>
                        <span className="text-xs text-slate-400">#{booking.id}</span>
                        <span
                          className={`rounded-full px-2 py-0.5 text-xs font-medium ${
                            isCancelled
                              ? 'bg-slate-100 text-slate-600'
                              : 'bg-emerald-50 text-emerald-700'
                          }`}
                        >
                          {booking.status}
                        </span>
                      </div>
                      <p className="text-sm text-slate-600">
                        {formatLocalRange(booking.startTime, booking.endTime)}
                      </p>
                      <p className="text-xs text-slate-500">{booking.userEmail}</p>
                    </div>

                    {!isCancelled && (
                      <button
                        type="button"
                        disabled={cancellingId === booking.id}
                        onClick={() => void handleCancel(booking.id)}
                        className="rounded-lg border border-red-200 bg-white px-3 py-1.5 text-sm font-medium text-red-700 transition hover:bg-red-50 disabled:opacity-50"
                      >
                        {cancellingId === booking.id ? 'Cancelling…' : 'Cancel'}
                      </button>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
        </section>
      </main>
    </div>
  );
}
