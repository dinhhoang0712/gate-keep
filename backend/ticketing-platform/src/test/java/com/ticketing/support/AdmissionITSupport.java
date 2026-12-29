package com.ticketing.support;

import com.ticketing.TestcontainersConfiguration;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.checkin.application.port.RegisterDeviceCommand;
import com.ticketing.checkin.application.port.RegisterDeviceUseCase;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.checkin.application.port.SubmitCheckinUseCase;
import com.ticketing.checkin.domain.model.CheckinRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Real-PostgreSQL fixtures for the BATCH-07 admission ITs (Testcontainers PostgreSQL; Kafka is the inert placeholder, no test here
 * asserts messaging; the isolation guard still verifies the effective endpoints). Every ticket is issued through the application
 * (guest invitation) so it carries a genuine signed QR.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
public abstract class AdmissionITSupport {

    protected static final String ORG = "organizer@example.com";

    @Autowired protected CreateEventUseCase createEvent;
    @Autowired protected CreateTicketTypeUseCase createTicketType;
    @Autowired protected InviteGuestsUseCase invite;
    @Autowired protected RegisterDeviceUseCase registerDevice;
    @Autowired protected SubmitCheckinUseCase submitCheckin;
    @Autowired protected UpdateEventUseCase updateEvent;
    @Autowired protected JdbcTemplate jdbc;

    protected UUID newEvent() {
        return createEvent.createEvent(new CreateEventCommand("B07 event " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null)).getEventId();
    }

    protected TicketType newType(UUID eventId, int maxEntries) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), 0, 50,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), maxEntries, 1));
    }

    protected Ticket ticket(UUID eventId, UUID typeId) {
        return invite.inviteGuests(new InviteGuestsCommand(eventId, typeId, List.of(new Guest("G", "g" + UUID.randomUUID() + "@example.com")), ORG)).get(0);
    }

    protected Ticket freshTicket(int maxEntries) {
        UUID eventId = newEvent();
        return ticket(eventId, newType(eventId, maxEntries).getTicketTypeId());
    }

    protected RegisteredDevice device(UUID eventId) {
        return registerDevice.registerDevice(new RegisterDeviceCommand("B07 gate " + UUID.randomUUID(), eventId, ORG));
    }

    protected String globalKey() {
        return device(null).plaintextApiKey();
    }

    protected CheckinRecord scan(String key, String qr) {
        return submitCheckin.submitCheckin(new SubmitCheckinCommand(key, qr, UUID.randomUUID(), Instant.now()));
    }

    protected void cancel(UUID eventId) {
        updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null, null, null,
                EventStatus.CANCELLED, null, null, null, false, "venue closed", ORG));
    }

    protected long accepted(UUID ticketId) {
        return jdbc.queryForObject("SELECT count(*) FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED'", Long.class, ticketId);
    }

    protected long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    protected String deviceStatus(UUID deviceId) {
        return jdbc.queryForObject("SELECT status FROM checkin_devices WHERE device_id = ?", String.class, deviceId);
    }
}
