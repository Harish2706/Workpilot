package com.labslot.booking;

import java.util.Locale;

import com.labslot.common.ConflictException;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.facility.FacilityService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final FacilityService facilityService;

    public BookingService(BookingRepository bookingRepository, FacilityService facilityService) {
        this.bookingRepository = bookingRepository;
        this.facilityService = facilityService;
    }

    @Transactional
    public BookingResponse createBooking(CreateBookingRequest request) {
        if (!facilityService.existsById(request.facilityId())) {
            throw new ResourceNotFoundException("Facility not found: " + request.facilityId());
        }

        boolean overlaps = bookingRepository.existsOverlappingBooking(
                request.facilityId(),
                request.startTime(),
                request.endTime()
        );
        if (overlaps) {
            throw new ConflictException("Time slot overlaps with an existing confirmed booking");
        }

        String normalizedEmail = request.userEmail().trim().toLowerCase(Locale.ROOT);
        Booking booking = new Booking(
                request.facilityId(),
                normalizedEmail,
                request.startTime(),
                request.endTime(),
                BookingStatus.CONFIRMED
        );
        return BookingResponse.from(bookingRepository.save(booking));
    }

    @Transactional
    public BookingResponse cancelBooking(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + id));
        if (booking.getStatus() != BookingStatus.CANCELLED) {
            booking.cancel();
        }
        return BookingResponse.from(booking);
    }
}
