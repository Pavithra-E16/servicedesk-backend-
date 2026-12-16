package com.sconex.ticketmanagement.customer;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import com.sconex.ticketmanagement.common.PageResponse;
import com.sconex.ticketmanagement.common.RecordStatus;
import com.sconex.ticketmanagement.customer.CustomerDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
@Tag(name = "Customers", description = "Customers are the business users of a project; they appear automatically")
public class CustomerController {

    private final CustomerService customers;
    private final CustomerUserService customerUsers;

    @GetMapping("/customers")
    @Operation(summary = "List the project's business users as customers (CUSTOMER_VIEW)",
            description = "Every user holding the BUSINESS_USER role in the project is listed; nothing is created "
                    + "by hand. Search matches name, code, email and username; sortable by id, customerName, "
                    + "customerCode, contactEmail, username, status, createdDate. Callers without TICKET_VIEW_ALL "
                    + "or TICKET_VIEW_GROUP only see themselves. A user who loses the role stays listed as INACTIVE; "
                    + "filter with status=ACTIVE for the active list.")
    public PageResponse<CustomerResponse> search(@PathVariable Long projectId,
            @RequestParam(required = false) String q, @RequestParam(required = false) RecordStatus status,
            Pageable pageable) {
        return customers.search(projectId, q, status, pageable);
    }

    @PutMapping("/customers/{customerId}")
    @Operation(summary = "Update description, phone and address (CUSTOMER_UPDATE)",
            description = "The name and contact email follow the business user and cannot be edited here.")
    public CustomerResponse update(@PathVariable Long projectId, @PathVariable Long customerId,
            @Valid @RequestBody UpdateCustomerRequest request) {
        return customers.update(projectId, customerId, request);
    }

    @GetMapping("/customers/{customerId}/users")
    @Operation(summary = "List customer users (CUSTOMER_VIEW), read-only")
    public List<CustomerUserResponse> users(@PathVariable Long projectId, @PathVariable Long customerId,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return customerUsers.list(projectId, customerId, includeInactive);
    }

    @GetMapping("/users/search")
    @Operation(summary = "Search existing users eligible for a support team (APPLICATION_GROUP_SUPPORT_ADD)",
            description = "Only active members of this project with a support role are returned.")
    public PageResponse<UserSummary> searchUsers(@PathVariable Long projectId,
            @RequestParam UserSearchPurpose purpose, @RequestParam(required = false) String q,
            Pageable pageable) {
        return customerUsers.searchEligible(projectId, purpose, q, pageable);
    }
}
