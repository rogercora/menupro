package com.menupro.server.database

import org.jetbrains.exposed.sql.Column
import org.jetbrains.exposed.sql.ColumnType
import org.jetbrains.exposed.sql.Table
import org.postgresql.util.PGobject

class PGEnum(enumTypeName: String, enumValue: String?) : PGobject() {
    init {
        type = enumTypeName
        value = enumValue
    }
}

class PGJsonb(jsonValue: String?) : PGobject() {
    init {
        type = "jsonb"
        value = jsonValue
    }
}

private class PgEnumColumnType(private val pgTypeName: String) : ColumnType<String>() {
    override fun sqlType(): String = pgTypeName

    override fun valueFromDB(value: Any): String = when (value) {
        is PGobject -> value.value ?: ""
        is String -> value
        else -> value.toString()
    }

    override fun notNullValueToDB(value: String): Any = PGEnum(pgTypeName, value)

    override fun nonNullValueToString(value: String): String = "'${value.replace("'", "''")}'::$pgTypeName"
}

private class PgJsonbColumnType : ColumnType<String>() {
    override fun sqlType(): String = "jsonb"

    override fun valueFromDB(value: Any): String = when (value) {
        is PGobject -> value.value ?: "[]"
        is String -> value
        else -> value.toString()
    }

    override fun notNullValueToDB(value: String): Any = PGJsonb(value)

    override fun nonNullValueToString(value: String): String = "'${value.replace("'", "''")}'::jsonb"
}

fun Table.pgEnum(columnName: String, pgTypeName: String): Column<String> =
    registerColumn(columnName, PgEnumColumnType(pgTypeName))

fun Table.pgJsonb(columnName: String): Column<String> =
    registerColumn(columnName, PgJsonbColumnType())
