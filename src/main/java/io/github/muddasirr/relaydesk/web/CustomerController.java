package io.github.muddasirr.relaydesk.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import io.github.muddasirr.relaydesk.ticket.TicketService;
import io.github.muddasirr.relaydesk.ticket.TicketViews.CustomerTicket;
import io.github.muddasirr.relaydesk.ticket.TicketViews.MessageView;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tickets")
public class CustomerController {

    private final TicketService tickets;

    public CustomerController(TicketService tickets) {
        this.tickets = tickets;
    }

    public record OpenTicket(@NotBlank @Size(max = 200) String subject, @NotBlank @Size(max = 20_000) String body) {}

    public record Reply(@NotBlank @Size(max = 20_000) String body) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CustomerTicket open(@Valid @RequestBody OpenTicket r, Authentication auth) {
        return tickets.open(auth.getName(), r.subject(), r.body());
    }

    @GetMapping
    List<CustomerTicket> mine(Authentication auth) {
        return tickets.mine(auth.getName());
    }

    @GetMapping("/{id}")
    CustomerTicket get(@PathVariable UUID id, Authentication auth) {
        return tickets.forCustomer(id, auth.getName());
    }

    @PostMapping("/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    MessageView reply(@PathVariable UUID id, @Valid @RequestBody Reply r, Authentication auth) {
        return tickets.customerReply(id, auth.getName(), r.body());
    }
}
