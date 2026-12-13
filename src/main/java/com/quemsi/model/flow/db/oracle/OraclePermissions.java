package com.quemsi.model.flow.db.oracle;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.flow.db.FlowStepPermissions;

/**
 * Oracle session privileges for Backup, Clear, Drop, and Restore.
 * The connected user owns objects in their own schema. Any other schema needs ANY TABLE privileges.
 */
public final class OraclePermissions {
	private static final List<String> OWNER_CREATE = List.of(
			"CREATE TABLE", "CREATE VIEW", "CREATE SEQUENCE", "CREATE PROCEDURE");

	private OraclePermissions() {
	}

	public static DatasourcePermissionReport inspect(Connection conn, Set<String> schemas, boolean readOnly) throws SQLException {
		String user = null;
		try (Statement statement = conn.createStatement();
				ResultSet rs = statement.executeQuery("SELECT USER FROM DUAL")) {
			if (rs.next()) {
				user = rs.getString(1);
			}
		}
		Set<String> privileges = new LinkedHashSet<>();
		try (Statement statement = conn.createStatement();
				ResultSet rs = statement.executeQuery("SELECT PRIVILEGE FROM SESSION_PRIVS")) {
			while (rs.next()) {
				String privilege = rs.getString(1);
				if (privilege != null && !privilege.isBlank()) {
					privileges.add(privilege.trim().toUpperCase(Locale.ROOT));
				}
			}
		}
		List<String> names = new ArrayList<>();
		if (schemas != null) {
			for (String schema : schemas) {
				if (schema != null && !schema.isBlank()) {
					names.add(schema.trim().toUpperCase(Locale.ROOT));
				}
			}
		}
		names.sort(String::compareTo);
		return evaluate(user, privileges, names, readOnly);
	}

	public static DatasourcePermissionReport evaluate(String user, Set<String> privileges, List<String> schemas, boolean readOnly) {
		Set<String> held = new LinkedHashSet<>();
		if (privileges != null) {
			for (String privilege : privileges) {
				if (privilege != null && !privilege.isBlank()) {
					held.add(privilege.trim().toUpperCase(Locale.ROOT));
				}
			}
		}
		List<String> names = schemas == null ? List.of() : schemas;
		String quotedUser = quote(user);
		if (names.isEmpty()) {
			DatasourcePermissionReport report = FlowStepPermissions.report(
					null, user, readOnly, false, false, false, false, Map.of());
			report.setNote("No schema to check.");
			return report;
		}

		boolean otherSchema = names.stream().anyMatch(schema -> user == null || !schema.equalsIgnoreCase(user));
		boolean ownSchema = names.stream().anyMatch(schema -> user != null && schema.equalsIgnoreCase(user));
		boolean selectAny = held.contains("SELECT ANY TABLE");
		boolean insertAny = held.contains("INSERT ANY TABLE");
		boolean deleteAny = held.contains("DELETE ANY TABLE");
		boolean createAny = held.contains("CREATE ANY TABLE");
		boolean dropAny = held.contains("DROP ANY TABLE");
		boolean alterAny = held.contains("ALTER ANY TABLE");

		boolean readRows = !otherSchema || selectAny;
		boolean readDefinitions = readRows;
		boolean writeRows = !otherSchema || (insertAny && deleteAny);
		boolean ownCreate = OWNER_CREATE.stream().allMatch(held::contains);
		boolean otherChange = createAny && dropAny && alterAny;
		boolean changeObjects = (!ownSchema || ownCreate) && (!otherSchema || otherChange);

		Map<String, String> grants = new LinkedHashMap<>();
		if (!readRows) {
			grants.put(FlowStepPermissions.READ_ROWS, "GRANT SELECT ANY TABLE TO " + quotedUser + ";");
		}
		if (!writeRows) {
			List<String> write = new ArrayList<>();
			if (!insertAny) {
				write.add("GRANT INSERT ANY TABLE TO " + quotedUser + ";");
			}
			if (!deleteAny) {
				write.add("GRANT DELETE ANY TABLE TO " + quotedUser + ";");
			}
			if (!write.isEmpty()) {
				grants.put(FlowStepPermissions.WRITE_ROWS, String.join("\n", write));
			}
		}
		if (!changeObjects) {
			List<String> change = new ArrayList<>();
			if (ownSchema) {
				for (String privilege : OWNER_CREATE) {
					if (!held.contains(privilege)) {
						change.add("GRANT " + privilege + " TO " + quotedUser + ";");
					}
				}
			}
			if (otherSchema) {
				if (!createAny) {
					change.add("GRANT CREATE ANY TABLE TO " + quotedUser + ";");
				}
				if (!dropAny) {
					change.add("GRANT DROP ANY TABLE TO " + quotedUser + ";");
				}
				if (!alterAny) {
					change.add("GRANT ALTER ANY TABLE TO " + quotedUser + ";");
				}
			}
			if (!change.isEmpty()) {
				grants.put(FlowStepPermissions.CHANGE_OBJECTS, String.join("\n", change));
			}
		}

		String databaseName = String.join(", ", names);
		return FlowStepPermissions.report(
				databaseName, user, readOnly, readRows, readDefinitions, writeRows, changeObjects, grants);
	}

	static String quote(String identifier) {
		String value = (identifier == null || identifier.isBlank()) ? "UNKNOWN" : identifier;
		return "\"" + value.replace("\"", "\"\"") + "\"";
	}
}
