package com.labslot.booking;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Query("""
            SELECT COUNT(b) > 0
            FROM Booking b
            WHERE b.facilityId = :facilityId
              AND b.status = com.labslot.booking.BookingStatus.CONFIRMED
              AND b.startTime < :endTime
              AND b.endTime > :startTime
            """)
    boolean existsOverlappingBooking(
            @Param("facilityId") Long facilityId,
            @Param("startTime") Instant startTime,
            @Param("endTime") Instant endTime
    );
}
