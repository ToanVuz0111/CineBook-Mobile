package com.cinebook.booking;

import com.cinebook.auth.CineBookPrincipal;
import com.cinebook.auth.Role;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingServiceTests {
    private final BookingRepository repository = mock(BookingRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final BookingService service = new BookingService(repository, mapper);
    private final CineBookPrincipal buyer = new CineBookPrincipal(17, "buyer", "unused", true, List.of(Role.CUSTOMER));

    @Test void rejectsCoercedAndOutOfRangeShowtimeIdsBeforeSql() {
        for (String input : List.of("null", "false", "0", "-3", "1.5", "\"17\"", "2147483648")) {
            var request = new BookingDtos.Request(mapper.readTree(input), mapper.readTree("[5]"), "SUCCESS");
            assertThatThrownBy(() -> service.create(buyer, request))
                    .isInstanceOf(BookingErrors.Failure.class).hasMessage("VALIDATION_ERROR");
        }
        verifyNoInteractions(repository);
    }

    @Test void passesTheRequestedSeatOrderAndSimulatedFailureToOneProcedureCall() {
        var request = new BookingDtos.Request(mapper.readTree("23"), mapper.readTree("[9,4]"), "FAILURE");
        service.create(buyer, request);
        verify(repository).create(buyer.userId(), 23, "[9,4]", "FAILURE");
        verifyNoMoreInteractions(repository);
    }
}
