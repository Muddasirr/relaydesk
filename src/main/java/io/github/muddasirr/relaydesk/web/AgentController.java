package io.github.muddasirr.relaydesk.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.github.muddasirr.relaydesk.ticket.Priority;
import io.github.muddasirr.relaydesk.ticket.StatsService;
import io.github.muddasirr.relaydesk.ticket.Status;
import io.github.muddasirr.relaydesk.ticket.TicketService;
import io.github.muddasirr.relaydesk.ticket.TicketViews.AgentTicket;
import io.github.muddasirr.relaydesk.ticket.TicketViews.MessageView;
import io.github.muddasirr.relaydesk.ticket.TicketViews.SearchHit;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/agent/api")
public class AgentController {

    private final TicketService tickets;
    private final StatsService stats;

    public AgentController(TicketService tickets, StatsService stats) {
        this.tickets = tickets;
        this.stats = stats;
    }

    public record AgentReply(@NotBlank @Size(max = 20_000) String body, boolean internal) {}

    public record TicketPatch(@NotNull Long version, Status status, Priority priority, String assigneeId) {}

    @GetMapping("/me")
    Map<String, Object> me(Authentication auth) {
        return Map.of("name", auth.getName(),
                "authorities", auth.getAuthorities().stream().map(Object::toString).sorted().toList());
    }

    @GetMapping("/queue")
    List<AgentTicket> queue() {
        return tickets.queue();
    }

    @PostMapping("/queue/next")
    ResponseEntity<AgentTicket> next(Authentication auth) {
        return tickets.claimNext(auth.getName()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/tickets/{id}")
    AgentTicket get(@PathVariable UUID id) {
        return tickets.forAgent(id);
    }

    @PostMapping("/tickets/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    MessageView reply(@PathVariable UUID id, @Valid @RequestBody AgentReply r, Authentication auth) {
        return tickets.agentReply(id, auth.getName(), r.body(), r.internal());
    }

    @PatchMapping("/tickets/{id}")
    AgentTicket update(@PathVariable UUID id, @Valid @RequestBody TicketPatch p) {
        return tickets.update(id, p.version(), p.status(), p.priority(), p.assigneeId());
    }

    @GetMapping("/search")
    List<SearchHit> search(@RequestParam("q") @NotBlank String q) {
        return tickets.search(q);
    }

    @GetMapping("/stats")
    StatsService.DeskStats stats() {
        return stats.stats();
    }
}
