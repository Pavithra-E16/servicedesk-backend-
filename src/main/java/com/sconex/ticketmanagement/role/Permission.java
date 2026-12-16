package com.sconex.ticketmanagement.role;

import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Table(name = "permissions")
@Getter
public class Permission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private String description;
    @Enumerated(EnumType.STRING)
    private Scope scope;

    // Phase 3 metadata. Null for a permission that has not been given a module yet.
    private String moduleCode;
    private String moduleName;
    private String moduleGroup;
    private Integer moduleOrder;
    private String permissionName;
    @Enumerated(EnumType.STRING)
    private ActionType actionType;
    private Integer displayOrder;
    @Column(name = "is_active")
    private boolean active = true;
}
