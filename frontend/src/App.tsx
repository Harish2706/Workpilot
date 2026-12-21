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

const THEME_STORAGE_KEY = 'labslot.theme';

function loadInitialDark(): boolean {
  try {
    return window.localStorage.getItem(THEME_STORAGE_KEY) === 'dark';
  } catch {
    return false;
  }
}

const FACILITY_BADGE_STYLES: Record<Facility['type'], string> = {
  LAB: 'bg-teal-50 text-teal-800 ring-teal-200 dark:bg-teal-950/60 dark:text-teal-300 dark:ring-teal-800',
  ROOM: 'bg-emerald-50 text-emerald-800 ring-emerald-200 dark:bg-emerald-950/60 dark:text-emerald-300 dark:ring-emerald-800',
  SEAT: 'bg-amber-50 text-amber-800 ring-amber-200 dark:bg-amber-950/60 dark:text-amber-300 dark:ring-amber-800',
};

export default function App() {
  const [darkMode, setDarkMode] = useState<boolean>(loadInitialDark);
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

  useEffect(() => {
    document.documentElement.classList.toggle('dark', darkMode);
    try {
      window.localStorage.setItem(THEME_STORAGE_KEY, darkMode ? 'dark' : 'light');
    } catch {
      // Ignore storage errors.
    }
  }, [darkMode]);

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
    <div className="min-h-screen border-t-2 border-teal-600 bg-stone-50 transition-colors dark:border-teal-500 dark:bg-zinc-950">
      <header className="border-b border-stone-200 bg-white dark:border-zinc-800 dark:bg-zinc-900">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-3 px-6 py-4">
          <div className="flex items-center gap-3">
            <span
              aria-hidden="true"
              className="flex h-9 w-9 items-center justify-center rounded-lg bg-teal-600 text-sm font-bold text-white dark:bg-teal-500 dark:text-zinc-950"
            >
              LS
            </span>
            <div>
              <h1 className="text-xl font-semibold tracking-tight text-stone-900 dark:text-zinc-100">
                LabSlot
              </h1>
              <p className="text-sm text-stone-500 dark:text-zinc-400">
                College lab, room &amp; seat reservations
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2 text-xs text-stone-500 dark:text-zinc-400">
            <span className="rounded-full bg-stone-100 px-2.5 py-1 font-medium text-stone-600 dark:bg-zinc-800 dark:text-zinc-300">
              {browserTimeZone}
            </span>
            <span className="hidden rounded-full bg-stone-100 px-2.5 py-1 font-mono text-stone-600 sm:inline dark:bg-zinc-800 dark:text-zinc-300">
              {API_BASE_URL}
            </span>
            <button
              type="button"
              onClick={() => setDarkMode((d) => !d)}
              aria-label={darkMode ? 'Switch to light theme' : 'Switch to dark theme'}
              className="rounded-full border border-stone-200 bg-stone-50 px-3 py-1 font-medium text-stone-700 transition hover:bg-stone-100 dark:border-zinc-700 dark:bg-zinc-800 dark:text-zinc-200 dark:hover:bg-zinc-700"
            >
              {darkMode ? '☀ Light' : '☾ Dark'}
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-5xl space-y-8 px-6 py-8">
        {/* Facility selection */}
        <section>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-base font-semibold text-stone-900 dark:text-zinc-100">
              1. Choose a facility
            </h2>
            <button
              type="button"
              onClick={() => void loadFacilities()}
              disabled={facilitiesLoading}
              className="text-sm font-medium text-teal-700 hover:text-teal-900 disabled:opacity-50 dark:text-teal-400 dark:hover:text-teal-300"
            >
              {facilitiesLoading ? 'Loading…' : 'Refresh'}
            </button>
          </div>

          {facilitiesError && (
            <div className="rounded-lg border border-red-200 bg-red-50 p-4 text-sm text-red-800 dark:border-red-900/70 dark:bg-red-950/50 dark:text-red-200">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <p>{facilitiesError}</p>
                <button
                  type="button"
                  onClick={() => void loadFacilities()}
                  className="rounded-md bg-red-700 px-3 py-1.5 text-xs font-medium text-white hover:bg-red-800 dark:bg-red-600 dark:hover:bg-red-500"
                >
                  Retry
                </button>
              </div>
            </div>
          )}

          {facilitiesLoading && facilities.length === 0 ? (
            <div className="space-y-3">
              <div className="flex items-center gap-2.5 text-sm text-stone-600 dark:text-zinc-400">
                <span
                  aria-hidden="true"
                  className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-stone-300 border-t-teal-600 dark:border-zinc-700 dark:border-t-teal-400"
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
                    className="h-24 animate-pulse rounded-xl border border-stone-200 bg-white p-4 dark:border-zinc-800 dark:bg-zinc-900"
                  >
                    <div className="h-4 w-40 rounded bg-stone-200 dark:bg-zinc-800" />
                    <div className="mt-3 h-3 w-24 rounded bg-stone-100 dark:bg-zinc-800/60" />
                  </div>
                ))}
              </div>
            </div>
          ) : (
            !facilitiesError &&
            facilities.length === 0 && (
              <p className="rounded-lg border border-stone-200 bg-white p-4 text-sm text-stone-600 dark:border-zinc-800 dark:bg-zinc-900 dark:text-zinc-400">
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
                        ? 'border-teal-600 bg-teal-50/50 ring-2 ring-teal-600/20 dark:border-teal-500 dark:bg-teal-950/30 dark:ring-teal-500/25'
                        : 'border-stone-200 bg-white hover:border-stone-300 dark:border-zinc-800 dark:bg-zinc-900 dark:hover:border-zinc-700'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <span className="font-semibold text-stone-900 dark:text-zinc-100">
                        {facility.name}
                      </span>
                      <span
                        className={`rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${FACILITY_BADGE_STYLES[facility.type]}`}
                      >
                        {facility.type}
                      </span>
                    </div>
                    <p className="mt-2 text-sm text-stone-600 dark:text-zinc-400">
                      Capacity:{' '}
                      <span className="font-medium text-stone-800 dark:text-zinc-200">
                        {facility.capacity}
                      </span>{' '}
                      {facility.capacity === 1 ? 'seat' : 'seats'}
                    </p>
                  </button>
                );
              })}
            </div>
          )}
        </section>

        {/* Booking form */}
        <section className="rounded-xl border border-stone-200 bg-white p-6 shadow-xs dark:border-zinc-800 dark:bg-zinc-900">
          <h2 className="text-base font-semibold text-stone-900 dark:text-zinc-100">
            2. Book a time slot
          </h2>
          <p className="mt-1 text-sm text-stone-500 dark:text-zinc-400">
            Selected:{' '}
            <span className="font-medium text-stone-800 dark:text-zinc-200">
              {selectedFacility ? selectedFacility.name : 'None'}
            </span>
          </p>

          <form onSubmit={(e) => void handleSubmit(e)} className="mt-5 space-y-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <label
                  htmlFor="email"
                  className="block text-sm font-medium text-stone-700 dark:text-zinc-300"
                >
                  College email
                </label>
                <input
                  id="email"
                  type="email"
                  required
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="alice@college.edu"
                  className="mt-1 w-full rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm text-stone-900 shadow-2xs focus:border-teal-600 focus:outline-none focus:ring-2 focus:ring-teal-600/20 dark:border-zinc-700 dark:bg-zinc-950 dark:text-zinc-100 dark:placeholder:text-zinc-500 dark:focus:border-teal-500 dark:focus:ring-teal-500/25"
                />
              </div>

              <div>
                <label
                  htmlFor="date"
                  className="block text-sm font-medium text-stone-700 dark:text-zinc-300"
                >
                  Date ({browserTimeZone})
                </label>
                <input
                  id="date"
                  type="date"
                  required
                  value={date}
                  onChange={(e) => setDate(e.target.value)}
                  className="mt-1 w-full rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm text-stone-900 shadow-2xs focus:border-teal-600 focus:outline-none focus:ring-2 focus:ring-teal-600/20 dark:border-zinc-700 dark:bg-zinc-950 dark:text-zinc-100 dark:[color-scheme:dark] dark:focus:border-teal-500 dark:focus:ring-teal-500/25"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label
                    htmlFor="startTime"
                    className="block text-sm font-medium text-stone-700 dark:text-zinc-300"
                  >
                    Start
                  </label>
                  <input
                    id="startTime"
                    type="time"
                    required
                    value={startTime}
                    onChange={(e) => setStartTime(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm text-stone-900 shadow-2xs focus:border-teal-600 focus:outline-none focus:ring-2 focus:ring-teal-600/20 dark:border-zinc-700 dark:bg-zinc-950 dark:text-zinc-100 dark:[color-scheme:dark] dark:focus:border-teal-500 dark:focus:ring-teal-500/25"
                  />
                </div>
                <div>
                  <label
                    htmlFor="endTime"
                    className="block text-sm font-medium text-stone-700 dark:text-zinc-300"
                  >
                    End
                  </label>
                  <input
                    id="endTime"
                    type="time"
                    required
                    value={endTime}
                    onChange={(e) => setEndTime(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-stone-300 bg-white px-3 py-2 text-sm text-stone-900 shadow-2xs focus:border-teal-600 focus:outline-none focus:ring-2 focus:ring-teal-600/20 dark:border-zinc-700 dark:bg-zinc-950 dark:text-zinc-100 dark:[color-scheme:dark] dark:focus:border-teal-500 dark:focus:ring-teal-500/25"
                  />
                </div>
              </div>
            </div>

            {startIsoPreview && endIsoPreview && (
              <p className="font-mono text-xs text-stone-500 dark:text-zinc-400">
                Sent as UTC: {startIsoPreview} → {endIsoPreview}
              </p>
            )}

            {formError && (
              <div
                role="alert"
                className="rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800 dark:border-red-900/70 dark:bg-red-950/50 dark:text-red-200"
              >
                {formError}
              </div>
            )}

            {formSuccess && (
              <div
                role="status"
                className="rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800 dark:border-emerald-900/70 dark:bg-emerald-950/50 dark:text-emerald-200"
              >
                {formSuccess}
              </div>
            )}

            <button
              type="submit"
              disabled={submitting || selectedFacilityId === null}
              className="inline-flex items-center justify-center rounded-lg bg-teal-600 px-4 py-2 text-sm font-medium text-white shadow-2xs transition hover:bg-teal-700 disabled:cursor-not-allowed disabled:opacity-50 dark:bg-teal-500 dark:text-zinc-950 dark:hover:bg-teal-400"
            >
              {submitting ? 'Booking…' : 'Create Booking'}
            </button>
          </form>
        </section>

        {/* Session bookings */}
        <section>
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-base font-semibold text-stone-900 dark:text-zinc-100">
              Your session bookings
            </h2>
            {bookings.length > 0 && (
              <button
                type="button"
                onClick={() => {
                  setBookings([]);
                  setCancelError(null);
                }}
                className="text-xs font-medium text-stone-500 hover:text-stone-800 dark:text-zinc-400 dark:hover:text-zinc-200"
              >
                Clear list
              </button>
            )}
          </div>

          {cancelError && (
            <div
              role="alert"
              className="mb-3 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800 dark:border-red-900/70 dark:bg-red-950/50 dark:text-red-200"
            >
              {cancelError}
            </div>
          )}

          {bookings.length === 0 ? (
            <p className="rounded-xl border border-dashed border-stone-300 bg-white p-6 text-center text-sm text-stone-500 dark:border-zinc-700 dark:bg-zinc-900 dark:text-zinc-400">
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
                    className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-stone-200 bg-white p-4 dark:border-zinc-800 dark:bg-zinc-900"
                  >
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-medium text-stone-900 dark:text-zinc-100">
                          {facilityName}
                        </span>
                        <span className="text-xs text-stone-400 dark:text-zinc-500">
                          #{booking.id}
                        </span>
                        <span
                          className={`rounded-full px-2 py-0.5 text-xs font-medium ${
                            isCancelled
                              ? 'bg-stone-100 text-stone-600 dark:bg-zinc-800 dark:text-zinc-400'
                              : 'bg-teal-50 text-teal-700 dark:bg-teal-950/60 dark:text-teal-300'
                          }`}
                        >
                          {booking.status}
                        </span>
                      </div>
                      <p className="text-sm text-stone-600 dark:text-zinc-400">
                        {formatLocalRange(booking.startTime, booking.endTime)}
                      </p>
                      <p className="text-xs text-stone-500 dark:text-zinc-500">
                        {booking.userEmail}
                      </p>
                    </div>

                    {!isCancelled && (
                      <button
                        type="button"
                        disabled={cancellingId === booking.id}
                        onClick={() => void handleCancel(booking.id)}
                        className="rounded-lg border border-red-200 bg-white px-3 py-1.5 text-sm font-medium text-red-700 transition hover:bg-red-50 disabled:opacity-50 dark:border-red-900/70 dark:bg-zinc-950 dark:text-red-400 dark:hover:bg-red-950/40"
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
