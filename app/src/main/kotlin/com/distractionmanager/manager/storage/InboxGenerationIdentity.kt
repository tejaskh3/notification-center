package com.distractionmanager.manager.storage

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** The composite primary key stores each generation once without repeating package names. */
internal fun SQLiteConnection.createInboxGenerationIdentity() {
    execSQL(
        """
        CREATE TABLE inbox_scope(
            id INTEGER PRIMARY KEY,
            packageName TEXT NOT NULL,
            profileId INTEGER NOT NULL,
            UNIQUE(packageName, profileId)
        )
        """.trimIndent(),
    )
    execSQL(
        """
        CREATE TABLE inbox_generation(
            scopeId INTEGER NOT NULL REFERENCES inbox_scope(id),
            sourceKey TEXT NOT NULL,
            generation INTEGER NOT NULL,
            PRIMARY KEY(scopeId, sourceKey, generation)
        ) WITHOUT ROWID
        """.trimIndent(),
    )
    execSQL(
        """
        CREATE TRIGGER inbox_generation_ignore_duplicate BEFORE INSERT ON inbox_entry
        WHEN EXISTS (
            SELECT 1 FROM inbox_generation
            WHERE scopeId = (SELECT id FROM inbox_scope WHERE packageName = NEW.sourcePackage AND profileId = NEW.profileId)
              AND sourceKey = NEW.sourceKey AND generation = NEW.generation
        )
        BEGIN SELECT RAISE(IGNORE); END
        """.trimIndent(),
    )
    execSQL(
        """
        CREATE TRIGGER inbox_generation_record AFTER INSERT ON inbox_entry
        BEGIN
            INSERT OR IGNORE INTO inbox_scope(packageName, profileId) VALUES (NEW.sourcePackage, NEW.profileId);
            INSERT INTO inbox_generation(scopeId, sourceKey, generation)
                SELECT id, NEW.sourceKey, NEW.generation FROM inbox_scope
                WHERE packageName = NEW.sourcePackage AND profileId = NEW.profileId;
        END
        """.trimIndent(),
    )
    execSQL(
        """
        CREATE TRIGGER inbox_generation_remove AFTER DELETE ON inbox_entry
        BEGIN
            DELETE FROM inbox_generation
            WHERE scopeId = (SELECT id FROM inbox_scope WHERE packageName = OLD.sourcePackage AND profileId = OLD.profileId)
              AND sourceKey = OLD.sourceKey AND generation = OLD.generation;
            DELETE FROM inbox_scope WHERE packageName = OLD.sourcePackage AND profileId = OLD.profileId
                AND NOT EXISTS (SELECT 1 FROM inbox_generation WHERE scopeId = inbox_scope.id);
        END
        """.trimIndent(),
    )
    execSQL(
        """
        CREATE TRIGGER inbox_generation_keep_identity BEFORE UPDATE OF sourcePackage, profileId, sourceKey, generation ON inbox_entry
        BEGIN SELECT RAISE(ABORT, 'Inbox generation identity is immutable'); END
        """.trimIndent(),
    )
}

internal object MigrateInboxGenerationIdentity : Migration(18, 19) {
    override fun migrate(connection: SQLiteConnection) {
        connection.createInboxGenerationIdentity()
        connection.execSQL(
            """
            INSERT INTO inbox_scope(packageName, profileId) SELECT DISTINCT sourcePackage, profileId FROM inbox_entry
            """.trimIndent(),
        )
        connection.execSQL(
            """
            INSERT INTO inbox_generation(scopeId, sourceKey, generation)
            SELECT scope.id, entry.sourceKey, entry.generation
            FROM inbox_entry AS entry JOIN inbox_scope AS scope
                ON scope.packageName = entry.sourcePackage AND scope.profileId = entry.profileId
            """.trimIndent(),
        )
        connection.execSQL("DROP INDEX index_inbox_entry_sourcePackage_profileId_sourceKey_generation")
    }
}
