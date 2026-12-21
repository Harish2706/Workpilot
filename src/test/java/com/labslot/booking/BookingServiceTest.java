package com.labslot.booking;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.labslot.common.ConflictException;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.facility.FacilityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private FacilityService facilityService;

    @InjectMocks
    private BookingService bookingService;

    @Test
    void createBookingSucceedsAndNormalizesEmail() {
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant end = start.plus(2, ChronoUnit.HOURS);
        CreateBookingRequest request = new CreateBookingRequest(1L, "  Student@College.edu ", start, end);

        when(facilityService.existsById(1L)).thenReturn(true);
        when(bookingRepository.existsOverlappingBooking(1L, start, end)).thenReturn(false);
        when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        BookingResponse response = bookingService.createBooking(request);

        ArgumentCaptor<Booking> captor = ArgumentCaptor.forClass(Booking.class);
        verify(bookingRepository).save(captor.capture());
        assertThat(captor.getValue().getUserEmail()).isEqualTo("student@college.edu");
        assertThat(response.facilityId()).isEqualTo(1L);
        assertThat(response.status()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void createBookingRejectsOverlappingSlot() {
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant end = start.plus(1, ChronoUnit.HOURS);
        CreateBookingRequest request = new CreateBookingRequest(1L, "a@college.edu", start, end);

        when(facilityService.existsById(1L)).thenReturn(true);
        when(bookingRepository.existsOverlappingBooking(1L, start, end)).thenReturn(true);

        assertThatThrownBy(() -> bookingService.createBooking(request))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("overlaps");

        verify(bookingRepository, never()).save(any());
    }

    @Test
    void createBookingRejectsUnknownFacility() {
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant end = start.plus(1, ChronoUnit.HOURS);
        CreateBookingRequest request = new CreateBookingRequest(99L, "a@college.edu", start, end);

        when(facilityService.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> bookingService.createBooking(request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");

        verify(bookingRepository, never()).existsOverlappingBooking(any(), any(), any());
    }

    @Test
    void cancelBookingMarksStatusCancelled() {
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant end = start.plus(1, ChronoUnit.HOURS);
        Booking booking = new Booking(1L, "a@college.edu", start, end, BookingStatus.CONFIRMED);

        when(bookingRepository.findById(7L)).thenReturn(Optional.of(booking));

        BookingResponse response = bookingService.cancelBooking(7L);

        assertThat(response.status()).isEqualTo(BookingStatus.CANCELLED);
    }

    @Test
    void cancelBookingIsIdempotentWhenAlreadyCancelled() {
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        Instant end = start.plus(1, ChronoUnit.HOURS);
        Booking booking = new Booking(1L, "a@college.edu", start, end, BookingStatus.CANCELLED);

        when(bookingRepository.findById(7L)).thenReturn(Optional.of(booking));

        BookingResponse response = bookingService.cancelBooking(7L);

        assertThat(response.status()).isEqualTo(BookingStatus.CANCELLED);
    }

    @Test
    void cancelBookingThrowsWhenNotFound() {
        when(bookingRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> bookingService.cancelBooking(404L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("404");
    }
}
