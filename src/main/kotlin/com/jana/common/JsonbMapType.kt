package com.jana.common

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.hibernate.engine.spi.SharedSessionContractImplementor
import org.hibernate.usertype.UserType
import java.io.Serializable
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

/**
 * Hibernate custom type that maps Kotlin Map<String,Any> / List<Any>
 * to a PostgreSQL TEXT column storing JSON.
 * Uses TEXT (not JSONB type OID) so it works without hypersistence-utils.
 * If you later want the real jsonb PostgreSQL type, swap `Types.VARCHAR`
 * for `Types.OTHER` and set columnDefinition="jsonb" on the column.
 */
class JsonbMapType : JsonbUserType<Map<*, *>>(Map::class.java)
class JsonbListType : JsonbUserType<List<*>>(List::class.java)

@Suppress("UNCHECKED_CAST")
open class JsonbUserType<T : Any>(private val clazz: Class<T>) : UserType<T> {

    private val mapper = ObjectMapper().apply { registerKotlinModule() }

    override fun getSqlType(): Int = Types.VARCHAR   // stored as TEXT, cast to jsonb in PG

    override fun returnedClass(): Class<T> = clazz

    override fun equals(x: T?, y: T?): Boolean = x == y
    override fun hashCode(x: T?): Int = x?.hashCode() ?: 0

    override fun nullSafeGet(
        rs: ResultSet,
        position: Int,
        owner: SharedSessionContractImplementor,
        p3: Any?
    ): T? {
        val raw = rs.getString(position) ?: return null
        return mapper.readValue(raw, mapper.typeFactory.constructType(clazz)) as T?
    }

    override fun nullSafeSet(
        st: PreparedStatement,
        value: T?,
        index: Int,
        owner: SharedSessionContractImplementor
    ) {
        if (value == null) st.setNull(index, Types.VARCHAR)
        else st.setObject(index, mapper.writeValueAsString(value), Types.OTHER)
    }

    override fun deepCopy(value: T?): T? {
        if (value == null) return null
        val json = mapper.writeValueAsString(value)
        return mapper.readValue(json, mapper.typeFactory.constructType(clazz)) as T?
    }

    override fun isMutable(): Boolean = true

    override fun disassemble(value: T?): Serializable? =
        if (value == null) null else mapper.writeValueAsString(value)

    override fun assemble(cached: Serializable?, owner: Any?): T? {
        if (cached == null) return null
        return mapper.readValue(cached as String, mapper.typeFactory.constructType(clazz)) as T?
    }
}
