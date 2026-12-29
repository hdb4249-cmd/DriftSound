package com.brgvlabs.driftsound

import androidx.sqlite.db.SupportSQLiteDatabase
import com.brgvlabs.driftsound.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class AppDatabaseMigrationTest {

    private fun loadSchemaV3(): String {
        val candidates = listOf(
            File("schemas/com.brgvlabs.driftsound.data.db.AppDatabase/3.json"),
            File("app/schemas/com.brgvlabs.driftsound.data.db.AppDatabase/3.json")
        )
        val schemaFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate Room schema 3.json in ${candidates.map { it.path }}")
        return schemaFile.readText()
    }

    private fun extractExpectedCreateSql(schemaJson: String, tableName: String): String {
        val pattern = Regex(
            """"tableName"\s*:\s*"${Regex.escape(tableName)}"\s*,\s*"createSql"\s*:\s*"([^"]+)""""
        )
        val match = pattern.find(schemaJson)
        assertNotNull("Expected table '$tableName' with createSql in schema 3.json", match)
        return match!!.groupValues[1].replace("\${TABLE_NAME}", tableName)
    }

    private fun normalizeSql(sql: String): String {
        return sql
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""\(\s+"""), "(")
            .replace(Regex("""\s+\)"""), ")")
            .replace(Regex("""\s*,\s*"""), ", ")
            .trim()
    }

    private fun createRecordingDatabase(executedStatements: MutableList<String>): SupportSQLiteDatabase {
        val classLoader = SupportSQLiteDatabase::class.java.classLoader
        return Proxy.newProxyInstance(
            classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.size == 1 && args[0] is String) {
                executedStatements.add(args[0] as String)
                Unit
            } else {
                throw UnsupportedOperationException(
                    "Unexpected SupportSQLiteDatabase call in migration test: ${method.name}"
                )
            }
        } as SupportSQLiteDatabase
    }

    @Test
    fun migration1To2_matchesRoomSchemaV3SynthPresets() {
        val schemaJson = loadSchemaV3()
        val expectedCreateSql = extractExpectedCreateSql(schemaJson, "synth_presets")
        val statements = mutableListOf<String>()

        assertEquals(1, AppDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, AppDatabase.MIGRATION_1_2.endVersion)

        AppDatabase.MIGRATION_1_2.migrate(createRecordingDatabase(statements))

        assertEquals("MIGRATION_1_2 should execute exactly one CREATE TABLE statement", 1, statements.size)
        assertEquals(
            "MIGRATION_1_2 SQL must strictly match Room schema 3.json for synth_presets",
            normalizeSql(expectedCreateSql),
            normalizeSql(statements.single())
        )
    }

    @Test
    fun migration2To3_matchesRoomSchemaV3UsageSessions() {
        val schemaJson = loadSchemaV3()
        val expectedCreateSql = extractExpectedCreateSql(schemaJson, "usage_sessions")
        val statements = mutableListOf<String>()

        assertEquals(2, AppDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, AppDatabase.MIGRATION_2_3.endVersion)

        AppDatabase.MIGRATION_2_3.migrate(createRecordingDatabase(statements))

        assertEquals("MIGRATION_2_3 should execute exactly one CREATE TABLE statement", 1, statements.size)
        assertEquals(
            "MIGRATION_2_3 SQL must strictly match Room schema 3.json for usage_sessions",
            normalizeSql(expectedCreateSql),
            normalizeSql(statements.single())
        )
    }

    private fun loadSchemaV4(): String {
        val candidates = listOf(
            File("schemas/com.brgvlabs.driftsound.data.db.AppDatabase/4.json"),
            File("app/schemas/com.brgvlabs.driftsound.data.db.AppDatabase/4.json")
        )
        val schemaFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate Room schema 4.json in ${candidates.map { it.path }}")
        return schemaFile.readText()
    }

    @Test
    fun schemaV3_containsExpectedDatabaseVersionAndTables() {
        val schemaJson = loadSchemaV3()
        assertTrue(
            "Schema version should be 3",
            Regex(""""version"\s*:\s*3\b""").containsMatchIn(schemaJson)
        )
        listOf("sounds", "custom_mixes", "synth_presets", "usage_sessions").forEach { table ->
            val createSql = extractExpectedCreateSql(schemaJson, table)
            assertTrue("Expected CREATE TABLE statement for $table", createSql.startsWith("CREATE TABLE IF NOT EXISTS `$table`"))
        }
    }

    @Test
    fun migration3To4_addsWaveLfoEnabledMatchingSchemaV4() {
        val schemaJson = loadSchemaV4()
        assertTrue(
            "Schema version should be 4",
            Regex(""""version"\s*:\s*4\b""").containsMatchIn(schemaJson)
        )
        val synthCreateSql = extractExpectedCreateSql(schemaJson, "synth_presets")
        assertTrue(
            "synth_presets in schema 4.json should include waveLfoEnabled INTEGER NOT NULL",
            synthCreateSql.contains("`waveLfoEnabled` INTEGER NOT NULL")
        )

        val statements = mutableListOf<String>()
        assertEquals(3, AppDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, AppDatabase.MIGRATION_3_4.endVersion)

        AppDatabase.MIGRATION_3_4.migrate(createRecordingDatabase(statements))

        assertEquals("MIGRATION_3_4 should execute one ALTER TABLE statement", 1, statements.size)
        assertEquals(
            "ALTER TABLE `synth_presets` ADD COLUMN `waveLfoEnabled` INTEGER NOT NULL DEFAULT 0",
            normalizeSql(statements.single())
        )
    }
}
