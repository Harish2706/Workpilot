export type FacilityType = 'LAB' | 'ROOM' | 'SEAT';

export interface Facility {
  id: number;
  name: string;
  type: FacilityType;
  capacity: number;
}

export type BookingStatus = 'CONFIRMED' | 'CANCELLED';

export interface Booking {
  id: number;
  facilityId: number;
  userEmail: string;
  startTime: string;
  endTime: string;
  status: BookingStatus;
}

export interface CreateBookingPayload {
  facilityId: number;
  userEmail: string;
  startTime: string;
  endTime: string;
}

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  error: string;
  message: string;
}
