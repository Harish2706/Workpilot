package com.labslot.booking;

import java.time.Instant;

public record BookingResponse(
        Long id,
        Long facilityId,
        String userEmail,
        Instant startTime,
        Instant endTime,
        BookingStatus status
) {
    public static BookingResponse from(Booking booking) {
        return new BookingResponse(
                booking.getId(),
                booking.getFacilityId(),
                booking.getUserEmail(),
                booking.getStartTime(),
                booking.getEndTime(),
                booking.getStatus()
        );
    }
}
