package com.quemsi.model.flow.db.postgres;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.flow.db.FlowStepPermissions;
import com.quemsi.model.util.CommonHelpers;

/**
 * PostgreSQL privileges for Backup, Clear, Drop, and Restore.
 * Drop requires membership in the owning role; CREATE on the schema is not enough.
 */
public final class PostgresPermissions {
	private static final String SQL_SESSION = """
SELECT current_database() AS db_name, current_user AS db_user, r.rolsuper AS is_super
FROM pg_catalog.pg_roles r
WHERE r.rolname = current_user
""";

	private static final String SQL_SCHEMAS = """
SELECT
	n.nspname AS schema_name,
	has_schema_privilege(current_user, n.oid, 'USAGE') AS can_usage,
	has_schema_privilege(current_user, n.oid, 'CREATE') AS can_create,
	COALESCE((
		SELECT bool_and(has_table_privilege(c.oid, 'SELECT'))
		FROM pg_catalog.pg_class c
		WHERE c.relnamespace = n.oid AND c.relkind IN ('r', 'p', 'v', 'm')
	), true) AS can_select,
	COALESCE((
		SELECT bool_and(has_table_privilege(c.oid, 'INSERT') AND has_table_privilege(c.oid, 'DELETE'))
		FROM pg_catalog.pg_class c
		WHERE c.relnamespace = n.oid AND c.relkind IN ('r', 'p')
	), true) AS can_write
FROM pg_catalog.pg_namespace n
WHERE n.nspname IN {inValues}
""";

	private static final String SQL_OWNERS = """
SELECT DISTINCT pg_catalog.pg_get_userbyid(c.relowner) AS owner_name
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname IN {inValues}
  AND c.relkind IN ('r', 'p', 'v', 'm', 'S', 'f')
  AND NOT pg_catalog.pg_has_role(current_user, c.relowner, 'USAGE')
""";

	private PostgresPermissions() {
	}

	public record SchemaAccess(
			String name,
			boolean exists,
			boolean usage,
			boolean select,
			boolean write,
			boolean create) {
	}

	public record Snapshot(
			String databaseName,
			String databaseUser,
			boolean superuser,
			List<SchemaAccess> schemas,
			List<String> missingOwners) {
	}

	public static DatasourcePermissionReport inspect(Connection conn, Set<String> schemas, boolean readOnly) throws SQLException {
		List<String> requested = new ArrayList<>();
		if (schemas != null) {
			for (String schema : schemas) {
				if (schema != null && !schema.isBlank()) {
					requested.add(schema.trim());
				}
			}
		}
		requested.sort(String::compareTo);

		String databaseName = null;
		String databaseUser = null;
		boolean superuser = false;
		try (PreparedStatement statement = conn.prepareStatement(SQL_SESSION);
				ResultSet rs = statement.executeQuery()) {
			if (rs.next()) {
				databaseName = rs.getString("db_name");
				databaseUser = rs.getString("db_user");
				superuser = flag(rs, "is_super");
			}
		}

		Map<String, SchemaAccess> found = new LinkedHashMap<>();
		List<String> missingOwners = new ArrayList<>();
		if (!requested.isEmpty()) {
			String schemaSql = CommonHelpers.addInParameter(SQL_SCHEMAS, requested.size());
			try (PreparedStatement statement = conn.prepareStatement(schemaSql)) {
				bind(statement, requested);
				try (ResultSet rs = statement.executeQuery()) {
					while (rs.next()) {
						String name = rs.getString("schema_name");
						found.put(name, new SchemaAccess(
								name, true, flag(rs, "can_usage"), flag(rs, "can_select"),
								flag(rs, "can_write"), flag(rs, "can_create")));
					}
				}
			}
			String ownerSql = CommonHelpers.addInParameter(SQL_OWNERS, requested.size());
			try (PreparedStatement statement = conn.prepareStatement(ownerSql)) {
				bind(statement, requested);
				try (ResultSet rs = statement.executeQuery()) {
					while (rs.next()) {
						String owner = rs.getString("owner_name");
						if (owner != null && !owner.isBlank() && !missingOwners.contains(owner)) {
							missingOwners.add(owner);
						}
					}
				}
			}
		}

		List<SchemaAccess> accesses = new ArrayList<>();
		for (String name : requested) {
			accesses.add(found.getOrDefault(name, new SchemaAccess(name, false, false, false, false, false)));
		}
		return evaluate(new Snapshot(databaseName, databaseUser, superuser, accesses, missingOwners), readOnly);
	}

	public static DatasourcePermissionReport evaluate(Snapshot snapshot, boolean readOnly) {
		List<SchemaAccess> schemas = snapshot.schemas() == null ? List.of() : snapshot.schemas();
		List<String> missingOwners = snapshot.missingOwners() == null ? List.of() : snapshot.missingOwners();
		boolean superuser = snapshot.superuser();
		String user = quoteIdent(snapshot.databaseUser());

		if (schemas.isEmpty()) {
			DatasourcePermissionReport report = FlowStepPermissions.report(
					snapshot.databaseName(), snapshot.databaseUser(), readOnly,
					false, false, false, false, Map.of());
			report.setNote("No schema to check.");
			return report;
		}

		List<String> missingSchemas = schemas.stream().filter(schema -> !schema.exists()).map(SchemaAccess::name).toList();
		boolean allPresent = missingSchemas.isEmpty();
		boolean readDefinitions = allPresent && schemas.stream().allMatch(schema -> superuser || schema.usage());
		boolean readRows = allPresent && schemas.stream().allMatch(schema -> superuser || schema.select());
		boolean writeRows = schemas.stream().allMatch(schema -> !schema.exists() || superuser || schema.write());
		boolean changeObjects = allPresent && missingOwners.isEmpty()
				&& schemas.stream().allMatch(schema -> superuser || schema.create());

		Map<String, String> grants = new LinkedHashMap<>();
		if (!superuser) {
			putJoined(grants, FlowStepPermissions.READ_DEFINITIONS, schemas.stream()
					.filter(schema -> schema.exists() && !schema.usage())
					.map(schema -> "GRANT USAGE ON SCHEMA " + quoteIdent(schema.name()) + " TO " + user + ";")
					.toList());
			putJoined(grants, FlowStepPermissions.READ_ROWS, schemas.stream()
					.filter(schema -> schema.exists() && !schema.select())
					.map(schema -> "GRANT SELECT ON ALL TABLES IN SCHEMA " + quoteIdent(schema.name()) + " TO " + user + ";")
					.toList());
			putJoined(grants, FlowStepPermissions.WRITE_ROWS, schemas.stream()
					.filter(schema -> schema.exists() && !schema.write())
					.map(schema -> "GRANT INSERT, DELETE ON ALL TABLES IN SCHEMA " + quoteIdent(schema.name()) + " TO " + user + ";")
					.toList());
			List<String> change = new ArrayList<>();
			for (SchemaAccess schema : schemas) {
				if (schema.exists() && !schema.create()) {
					change.add("GRANT CREATE ON SCHEMA " + quoteIdent(schema.name()) + " TO " + user + ";");
				}
			}
			for (String owner : new LinkedHashSet<>(missingOwners)) {
				change.add("GRANT " + quoteIdent(owner) + " TO " + user + ";");
			}
			putJoined(grants, FlowStepPermissions.CHANGE_OBJECTS, change);
		}

		DatasourcePermissionReport report = FlowStepPermissions.report(
				snapshot.databaseName(), snapshot.databaseUser(), readOnly,
				readRows, readDefinitions, writeRows, changeObjects, grants);
		if (!missingSchemas.isEmpty()) {
			String listed = String.join(", ", missingSchemas.stream().map(PostgresPermissions::quoteIdent).toList());
			report.setNote(missingSchemas.size() == 1
					? "Schema " + listed + " was not found."
					: "Schemas " + listed + " were not found.");
		}
		return report;
	}

	private static void putJoined(Map<String, String> grants, String capability, List<String> statements) {
		if (statements == null || statements.isEmpty()) {
			return;
		}
		grants.put(capability, String.join("\n", statements));
	}

	static String quoteIdent(String identifier) {
		String value = (identifier == null || identifier.isBlank()) ? "unknown" : identifier;
		return "\"" + value.replace("\"", "\"\"") + "\"";
	}

	private static void bind(PreparedStatement statement, List<String> values) throws SQLException {
		for (int i = 0; i < values.size(); i++) {
			statement.setString(i + 1, values.get(i));
		}
	}

	private static boolean flag(ResultSet rs, String column) throws SQLException {
		boolean value = rs.getBoolean(column);
		return !rs.wasNull() && value;
	}
}
