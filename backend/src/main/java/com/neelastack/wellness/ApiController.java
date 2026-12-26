package com.neelastack.wellness;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApiController {
    private final RegistrationService service;
    private final BatchRepository batches;
    private final RegistrationRepository registrations;

    ApiController(RegistrationService service, BatchRepository batches, RegistrationRepository registrations) {
        this.service = service;
        this.batches = batches;
        this.registrations = registrations;
    }

    @PostMapping("/api/registrations")
    ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegistrationRequest request) {
        try {
            service.register(request);
        } catch (DataIntegrityViolationException e) {
            // Two identical submissions raced: the unique constraint kept one.
            if (!String.valueOf(e.getMessage()).contains("registration_once")) {
                throw e;
            }
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("status", "received"));
    }

    @GetMapping("/api/challenge/batches")
    List<Map<String, Object>> seats() {
        return batches.findAll().stream()
                .map(b -> Map.<String, Object>of(
                        "id", b.getId(),
                        "seatsLeft", Math.max(0, b.getCapacity() - registrations.countByKindAndBatch("challenge", b.getId()))))
                .toList();
    }

    @GetMapping("/api/admin/registrations")
    List<Registration> list() {
        return registrations.findAllByOrderByCreatedAtDesc();
    }

    @GetMapping(value = "/api/admin/registrations.csv", produces = "text/csv;charset=UTF-8")
    ResponseEntity<String> csv() {
        String rows = registrations.findAllByOrderByCreatedAtDesc().stream()
                .map(r -> Stream.of(r.getCreatedAt().toString(), r.getOffer(), r.getBatch(), r.getName(), r.getPhone(), r.getEmail())
                        .map(ApiController::cell)
                        .collect(Collectors.joining(",")))
                .collect(Collectors.joining("\r\n"));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=registrations.csv")
                .body("created,offer,batch,name,phone,email\r\n" + rows);
    }

    /** Quotes a value and stops spreadsheets from running it as a formula. */
    static String cell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
