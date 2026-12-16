package com.sconex.ticketmanagement.customer;

import java.time.Instant;

import com.sconex.ticketmanagement.common.RecordStatus;
import jakarta.validation.constraints.*;

public final class CustomerDtos {

    private CustomerDtos() {
    }

    /**
     * Customers are created automatically for business users, so only the contact details a person can add
     * are editable. The name and contact email follow the user, the code is permanent.
     */
    public record UpdateCustomerRequest(
            @Size(max = 1000) String description,
            @Size(max = 40) String contactPhone,
            @Size(max = 500) String address) {
    }

    /** userId, username and fullName are the business user the customer stands for. */
    public record CustomerResponse(Long id, Long projectId, String customerName, String customerCode,
            String description, String contactEmail, String contactPhone, String address, RecordStatus status,
            Long createdBy, Instant createdDate, Long updatedBy, Instant updatedDate, Long userId, String username,
            String fullName, long groupCount, long applicationCount) {
    }

    public record CustomerUserResponse(Long id, Long customerId, Long userId, String username, String fullName,
            String email, boolean userActive, String customerUserType, boolean primary, RecordStatus status,
            Instant createdDate, Instant updatedDate) {
    }

    public enum UserSearchPurpose {
        SUPPORT
    }

    public record UserSummary(Long id, String username, String fullName, String email) {
    }
}
