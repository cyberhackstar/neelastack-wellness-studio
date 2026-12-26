package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AdminController {
    record StatusRequest(@NotNull @Pattern(regexp = "new|contacted") String status) {}

    record CapacityRequest(@NotNull @Min(0) @Max(1000) Integer capacity) {}

    private final ClassRepository classes;
    private final BatchRepository batches;
    private final RegistrationRepository registrations;

    AdminController(ClassRepository classes, BatchRepository batches, RegistrationRepository registrations) {
        this.classes = classes;
        this.batches = batches;
        this.registrations = registrations;
    }

    @GetMapping("/api/classes")
    List<ClassSlot> schedule() {
        return classes.findAll(Sort.by("day", "time"));
    }

    @PostMapping("/api/admin/classes")
    @ResponseStatus(HttpStatus.CREATED)
    ClassSlot add(@Valid @RequestBody ClassRequest request) {
        return classes.save(new ClassSlot(request));
    }

    @PutMapping("/api/admin/classes/{id}")
    @Transactional
    public ClassSlot change(@PathVariable Long id, @Valid @RequestBody ClassRequest request) {
        ClassSlot slot = classes.findById(id).orElseThrow(AdminController::missing);
        slot.apply(request);
        return slot;
    }

    @DeleteMapping("/api/admin/classes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable Long id) {
        classes.deleteById(id);
    }

    @PutMapping("/api/admin/registrations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void status(@PathVariable Long id, @Valid @RequestBody StatusRequest request) {
        registrations.findById(id).orElseThrow(AdminController::missing).setStatus(request.status());
    }

    /** Removes the person's details, which also frees their seat. */
    @DeleteMapping("/api/admin/registrations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void erase(@PathVariable Long id) {
        registrations.deleteById(id);
    }

    @GetMapping("/api/admin/batches")
    List<Map<String, Object>> seats() {
        return batches.findAll(Sort.by("id")).stream()
                .map(b -> Map.<String, Object>of(
                        "id", b.getId(),
                        "capacity", b.getCapacity(),
                        "taken", registrations.countByKindAndBatch("challenge", b.getId())))
                .toList();
    }

    @PutMapping("/api/admin/batches/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void capacity(@PathVariable String id, @Valid @RequestBody CapacityRequest request) {
        batches.lock(id).orElseThrow(AdminController::missing).setCapacity(request.capacity());
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
