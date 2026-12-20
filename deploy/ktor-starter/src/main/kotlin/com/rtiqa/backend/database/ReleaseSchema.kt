package com.rtiqa.backend.database

import java.sql.Connection

/** A build has one database contract. A failed probe never selects an older contract. */
internal object ReleaseSchema {
    val migrations = checkNotNull(javaClass.getResourceAsStream("/db/release.txt"))
        .bufferedReader().use { it.readLines() }
        .also { files ->
            check(files.size in 14..19)
            files.forEachIndexed { index, file ->
                check(Regex("V${index + 1}__[a-z0-9_]+[.]sql").matches(file))
                check(ReleaseSchema::class.java.getResource("/db/migration/$file") != null)
            }
        }

    val gameSync = migrations.size >= 15
    val globalCurriculum = migrations.size >= 18
    val logicCup = migrations.size >= 19
    val supportedGames = when {
        migrations.size >= 17 -> linkedSetOf("MATH_SPEED", "MEMORY_MATRIX")
        migrations.size == 16 -> setOf("MATH_SPEED")
        else -> emptySet()
    }
    val profileCoins = if (gameSync) "coins" else "0 AS coins"

    // V9 intentionally grants the runtime SELECT(version) only. The operator migration
    // plan separately validates filenames and checksums under the migration lock.
    fun ready(connection: Connection): Boolean {
        val features = if (gameSync) """
            has_column_privilege('mobile.profiles','coins','SELECT')
            AND has_column_privilege('mobile.user_game_records','session_id','SELECT')
            AND NOT has_column_privilege('mobile.profiles','coins','UPDATE')
            AND NOT has_any_column_privilege('mobile.user_game_records','INSERT,UPDATE')
            AND NOT has_table_privilege('mobile.user_game_records','DELETE,TRUNCATE')
            AND NOT EXISTS (
                SELECT FROM pg_proc p
                CROSS JOIN LATERAL aclexplode(COALESCE(p.proacl,acldefault('f',p.proowner))) acl
                WHERE p.oid='mobile.record_verified_game_session(text,text,text,text,integer,integer,integer,integer,integer,timestamptz,boolean,text)'::regprocedure
                    AND acl.grantee=0 AND acl.privilege_type='EXECUTE')
            AND has_function_privilege(
                'mobile.record_verified_game_session(text,text,text,text,integer,integer,integer,integer,integer,timestamptz,boolean,text)',
                'EXECUTE')
        """ else """
            NOT EXISTS (SELECT FROM pg_attribute WHERE NOT attisdropped AND
                ((attrelid='mobile.profiles'::regclass AND attname='coins') OR
                 (attrelid='mobile.user_game_records'::regclass AND attname='session_id')))
            AND NOT EXISTS (SELECT FROM pg_proc WHERE pronamespace='mobile'::regnamespace
                AND proname='record_verified_game_session')
            AND NOT has_any_column_privilege('mobile.user_game_records','SELECT,INSERT,UPDATE')
        """
        val curriculumFeatures = if (globalCurriculum) """
            to_regclass('mobile.curriculum_frameworks') IS NOT NULL
            AND to_regclass('mobile.course_units') IS NOT NULL
            AND has_table_privilege('mobile.curriculum_frameworks','SELECT')
            AND has_table_privilege('mobile.course_units','SELECT')
            AND has_column_privilege('mobile.courses','program_type','SELECT')
            AND has_column_privilege('mobile.courses','curriculum_framework_id','INSERT')
            AND has_column_privilege('mobile.lessons','unit_id','INSERT')
            AND has_column_privilege('mobile.enrollments','organization_id','INSERT')
        """ else """
            to_regclass('mobile.curriculum_frameworks') IS NULL
            AND to_regclass('mobile.course_units') IS NULL
        """
        val tournamentFeatures = if (logicCup) """
            has_function_privilege('mobile.logic_cup_state()', 'EXECUTE')
            AND has_function_privilege('mobile.logic_cup_entry(text,jsonb)', 'EXECUTE')
            AND has_function_privilege('mobile.logic_cup_questions(uuid)', 'EXECUTE')
            AND NOT has_any_column_privilege('mobile.tournament_questions', 'SELECT,INSERT,UPDATE')
            AND NOT has_any_column_privilege('mobile.tournament_participants', 'SELECT,INSERT,UPDATE')
            AND NOT has_any_column_privilege('mobile.tournament_answers', 'SELECT,INSERT,UPDATE')
            AND NOT has_table_privilege('mobile.tournament_participants', 'DELETE,TRUNCATE')
            AND NOT has_table_privilege('mobile.tournament_answers', 'DELETE,TRUNCATE')
            AND NOT EXISTS (
                SELECT FROM pg_proc p
                CROSS JOIN LATERAL aclexplode(COALESCE(p.proacl, acldefault('f',p.proowner))) acl
                WHERE p.pronamespace='mobile'::regnamespace AND p.proname IN
                    ('logic_cup_entry','logic_cup_state','logic_cup_questions')
                    AND acl.grantee=0 AND acl.privilege_type='EXECUTE')
        """ else "TRUE"
        return connection.prepareStatement("""
            SELECT current_setting('server_version_num')::int >= 170000
                AND session_user = current_user AND current_user = 'rtiqa_runtime'
                AND rolcanlogin AND NOT (rolsuper OR rolbypassrls OR rolcreatedb OR rolcreaterole OR rolreplication)
                AND NOT has_schema_privilege(current_user, 'mobile', 'CREATE')
                AND (SELECT array_agg(version ORDER BY version) FROM mobile.schema_history)
                    = ARRAY(SELECT generate_series(1, ?))
                AND NOT EXISTS (SELECT FROM pg_class WHERE relnamespace='mobile'::regnamespace
                    AND relkind IN ('r','p') AND (NOT relrowsecurity OR NOT row_security_active(oid)))
                AND has_table_privilege('mobile.profiles','SELECT')
                AND has_column_privilege('mobile.profiles','id','INSERT')
                AND has_column_privilege('mobile.profiles','name','INSERT')
                AND has_column_privilege('mobile.profiles','email','INSERT')
                AND has_column_privilege('mobile.profiles','email','UPDATE')
                AND NOT has_column_privilege('mobile.profiles','level_xp','UPDATE')
                AND has_column_privilege('mobile.user_child_safety','user_id','INSERT')
                AND has_table_privilege('mobile.effective_safety','SELECT')
                AND has_column_privilege('mobile.progress_records','fraction','UPDATE')
                AND mobile.live_session(NULL::uuid) IS FALSE
                AND ($features)
                AND ($curriculumFeatures)
                AND ($tournamentFeatures)
            FROM pg_roles WHERE rolname=current_user
        """.trimIndent()).use { statement ->
            statement.setInt(1, migrations.size)
            statement.executeQuery().use { rows -> rows.next() && rows.getBoolean(1) }
        }
    }
}
