package com.quemsi.model.flow.db.mysql;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.flow.db.FlowStepPermissions;

/**
 * Reads {@code SHOW GRANTS} and decides which flow steps the MySQL account can run.
 * Schema-wide and global grants count. Grants on a single table do not.
 */
public final class MysqlPermissions {
	private static final Pattern GRANT_ON = Pattern.compile(
			"(?is)^GRANT\\s+(.+?)\\s+ON\\s+((?:`(?:``|[^`])*`|[A-Za-z0-9_$*]+))\\.((?:`(?:``|[^`])*`|\\*|[A-Za-z0-9_$]+))\\s+TO\\s+");

	private static final List<String> CHANGE_PRIVILEGES = List.of("CREATE", "DROP", "ALTER", "INDEX");

	private MysqlPermissions() {
	}

	public static DatasourcePermissionReport inspect(Connection conn, String databaseName, boolean readOnly) throws SQLException {
		String database = databaseName == null ? "" : databaseName.trim();
		String currentUser = null;
		if (database.isEmpty()) {
			try (Statement statement = conn.createStatement();
					ResultSet rs = statement.executeQuery("SELECT DATABASE()")) {
				if (rs.next()) {
					database = rs.getString(1);
				}
			}
		}
		try (Statement statement = conn.createStatement();
				ResultSet rs = statement.executeQuery("SELECT CURRENT_USER()")) {
			if (rs.next()) {
				currentUser = rs.getString(1);
			}
		}
		if (database == null || database.isBlank()) {
			DatasourcePermissionReport report = FlowStepPermissions.report(
					null, accountLabel(currentUser), readOnly, false, false, false, false, Map.of());
			report.setNote("No MySQL database selected.");
			return report;
		}

		List<String> grants = new ArrayList<>();
		try (Statement statement = conn.createStatement();
				ResultSet rs = statement.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
			while (rs.next()) {
				grants.add(rs.getString(1));
			}
		}
		boolean hasViews = false;
		try (PreparedStatement statement = conn.prepareStatement(
				"SELECT COUNT(*) FROM information_schema.views WHERE table_schema = ?")) {
			statement.setString(1, database);
			try (ResultSet rs = statement.executeQuery()) {
				hasViews = rs.next() && rs.getLong(1) > 0;
			}
		}
		return evaluate(database, currentUser, grants, hasViews, readOnly);
	}

	public static DatasourcePermissionReport evaluate(
			String database, String currentUser, List<String> grantLines, boolean hasViews, boolean readOnly) {
		List<String> lines = grantLines == null ? List.of() : grantLines;
		boolean all = covers(lines, database, "ALL");
		boolean select = all || covers(lines, database, "SELECT");
		boolean insert = all || covers(lines, database, "INSERT");
		boolean delete = all || covers(lines, database, "DELETE");
		boolean showView = all || covers(lines, database, "SHOW VIEW");
		boolean change = all || CHANGE_PRIVILEGES.stream().allMatch(privilege -> covers(lines, database, privilege));

		boolean readRows = select;
		boolean writeRows = insert && delete;
		boolean readDefinitions = !hasViews || showView;
		boolean changeObjects = change;

		String target = grantTarget(currentUser);
		String schema = backtick(database);
		Map<String, String> grants = new LinkedHashMap<>();
		if (!readDefinitions) {
			grants.put(FlowStepPermissions.READ_DEFINITIONS, "GRANT SHOW VIEW ON " + schema + ".* TO " + target + ";");
		}
		if (!readRows) {
			grants.put(FlowStepPermissions.READ_ROWS, "GRANT SELECT ON " + schema + ".* TO " + target + ";");
		}
		if (!writeRows) {
			grants.put(FlowStepPermissions.WRITE_ROWS, "GRANT INSERT, DELETE ON " + schema + ".* TO " + target + ";");
		}
		if (!changeObjects) {
			grants.put(FlowStepPermissions.CHANGE_OBJECTS, "GRANT CREATE, DROP, ALTER, INDEX ON " + schema + ".* TO " + target + ";");
		}
		return FlowStepPermissions.report(database, accountLabel(currentUser), readOnly, readRows, readDefinitions, writeRows, changeObjects, grants);
	}

	/**
	 * True when {@code privilege} is granted globally or on every table in {@code database}.
	 * {@code ALL} matches {@code ALL} and {@code ALL PRIVILEGES}.
	 */
	public static boolean covers(List<String> grantLines, String database, String privilege) {
		if (grantLines == null || privilege == null) {
			return false;
		}
		for (String line : grantLines) {
			if (line == null || line.indexOf('(') >= 0) {
				continue;
			}
			Matcher matcher = GRANT_ON.matcher(line.trim());
			if (!matcher.find()) {
				continue;
			}
			String object = unquote(matcher.group(3));
			if (!"*".equals(object)) {
				continue;
			}
			String schema = unquote(matcher.group(2));
			boolean global = "*".equals(schema);
			boolean sameDatabase = database != null && schema.equalsIgnoreCase(database);
			if (!global && !sameDatabase) {
				continue;
			}
			for (String granted : matcher.group(1).split(",")) {
				String name = granted.trim();
				if (isAll(name) || privilege.equalsIgnoreCase(name)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean isAll(String privilege) {
		return "ALL".equalsIgnoreCase(privilege) || "ALL PRIVILEGES".equalsIgnoreCase(privilege);
	}

	static String grantTarget(String currentUser) {
		String value = currentUser == null ? "" : currentUser.trim();
		if (value.startsWith("'") && value.contains("'@")) {
			int split = value.indexOf("'@");
			String user = value.substring(1, split).replace("''", "'");
			String host = value.substring(split + 2).replace("'", "");
			return backtick(user) + "@" + backtick(host.isBlank() ? "%" : host);
		}
		int at = value.lastIndexOf('@');
		String user = at < 0 ? value : value.substring(0, at);
		String host = at < 0 || at == value.length() - 1 ? "%" : value.substring(at + 1);
		return backtick(user) + "@" + backtick(host);
	}

	static String accountLabel(String currentUser) {
		if (currentUser == null || currentUser.isBlank()) {
			return "unknown";
		}
		return currentUser.trim();
	}

	static String backtick(String identifier) {
		String value = (identifier == null || identifier.isBlank()) ? "unknown" : identifier;
		return "`" + value.replace("`", "``") + "`";
	}

	private static String unquote(String identifier) {
		if (identifier == null) {
			return "";
		}
		String value = identifier.trim();
		if (value.length() >= 2 && value.startsWith("`") && value.endsWith("`")) {
			value = value.substring(1, value.length() - 1).replace("``", "`");
		}
		return value;
	}
}
