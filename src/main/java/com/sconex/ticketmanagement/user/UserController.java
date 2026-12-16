package com.sconex.ticketmanagement.user;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.user.UserDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "Requires global permission USER_MANAGE")
public class UserController {

    private final UserService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create user")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return service.create(request);
    }

    @GetMapping
    @Operation(summary = "List and search users")
    public PageResponse<UserResponse> search(@RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active, Pageable pageable) {
        return service.search(q, active, pageable);
    }

    @GetMapping("/{userId}")
    public UserResponse get(@PathVariable Long userId) {
        return service.get(userId);
    }

    @PutMapping("/{userId}")
    public UserResponse update(@PathVariable Long userId, @Valid @RequestBody UpdateUserRequest request) {
        return service.update(userId, request);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a user with no history; 409 if related records exist (deactivate instead)")
    public void delete(@PathVariable Long userId) {
        service.delete(userId);
    }

    @PatchMapping("/{userId}/status")
    @Operation(summary = "Activate or deactivate a user")
    public UserResponse status(@PathVariable Long userId, @Valid @RequestBody StatusRequest request) {
        return service.setActive(userId, request.active());
    }
}
