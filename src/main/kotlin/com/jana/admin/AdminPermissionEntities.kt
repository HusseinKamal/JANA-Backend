package com.jana.admin

import com.jana.auth.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.CreationTimestamp
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

/** A named permission code (e.g. MANAGE_TEACHERS). Seeded at migration time. */
@Entity
@Table(name = "admin_permissions")
class AdminPermission(

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @Column(nullable = false, unique = true, length = 100)
    var code: String,

    @Column
    var description: String? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)

/** Grants one [AdminPermission] to one admin user. */
@Entity
@Table(
    name = "admin_role_assignments",
    uniqueConstraints = [UniqueConstraint(columnNames = ["admin_user_id", "permission_code"])]
)
class AdminRoleAssignment(

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "admin_user_id", nullable = false)
    var adminUser: User,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "permission_code", referencedColumnName = "code", nullable = false)
    var permission: AdminPermission,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "granted_by")
    var grantedBy: User? = null,

    @CreationTimestamp
    @Column(name = "granted_at", updatable = false, nullable = false)
    var grantedAt: Instant? = null
)

@Repository
interface AdminPermissionRepository : JpaRepository<AdminPermission, UUID> {
    fun findByCode(code: String): AdminPermission?
}

@Repository
interface AdminRoleAssignmentRepository : JpaRepository<AdminRoleAssignment, UUID> {

    @Query("SELECT a FROM AdminRoleAssignment a WHERE a.adminUser.id = :adminUserId")
    fun findAllByAdminUserId(adminUserId: UUID): List<AdminRoleAssignment>

    @Query("SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END FROM AdminRoleAssignment a WHERE a.adminUser.id = :adminUserId AND a.permission.code = :permissionCode")
    fun existsByAdminUserIdAndPermissionCode(adminUserId: UUID, permissionCode: String): Boolean

    @Query("SELECT a FROM AdminRoleAssignment a WHERE a.adminUser.id = :adminUserId AND a.permission.code = :permissionCode")
    fun findByAdminUserIdAndPermissionCode(adminUserId: UUID, permissionCode: String): AdminRoleAssignment?
}
