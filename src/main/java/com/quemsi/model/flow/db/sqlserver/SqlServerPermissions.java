package com.quemsi.model.flow.db.sqlserver;

import java.util.ArrayList;
import java.util.List;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.dto.DatasourcePermissionReport.GrantHint;
import com.quemsi.model.dto.DatasourcePermissionReport.StepPermission;

/**
 * Maps a SQL Server permission snapshot to Backup, Clear, Drop, and Restore.
 * The definition probe is authoritative: a denied catalog query blocks every step that reads the model.
 */
public final class SqlServerPermissions {
	public static final String BACKUP = "Backup";
	public static final String CLEAR = "Clear";
	public static final String DROP = "Drop";
	public static final String RESTORE = "Restore";

	public static final String READ_ROWS = "READ_ROWS";
	public static final String READ_DEFINITIONS = "READ_DEFINITIONS";
	public static final String WRITE_ROWS = "WRITE_ROWS";
	public static final String CHANGE_OBJECTS = "CHANGE_OBJECTS";

	private SqlServerPermissions() {
	}

	public record Snapshot(
			String databaseName,
			String databaseUser,
			boolean owner,
			boolean dataReader,
			boolean dataWriter,
			boolean ddlAdmin,
			boolean select,
			boolean insert,
			boolean delete,
			boolean alter,
			boolean createTable,
			boolean viewDefinition,
			boolean definitionProbeOk) {
	}

	public static DatasourcePermissionReport evaluate(Snapshot snapshot, boolean readOnly) {
		boolean readRows = snapshot.owner() || snapshot.dataReader() || snapshot.select();
		boolean writeRows = snapshot.owner() || snapshot.dataWriter() || (snapshot.insert() && snapshot.delete());
		boolean changeObjects = snapshot.owner() || snapshot.ddlAdmin() || (snapshot.alter() && snapshot.createTable());
		boolean readDefinitions = snapshot.definitionProbeOk();

		boolean backup = readRows && readDefinitions;
		boolean clear = readDefinitions && writeRows;
		boolean drop = readDefinitions && changeObjects;
		boolean restore = readDefinitions && writeRows && changeObjects;

		List<StepPermission> steps = new ArrayList<>();
		steps.add(step(BACKUP, backup));
		if (!readOnly) {
			steps.add(step(CLEAR, clear));
			steps.add(step(DROP, drop));
			steps.add(step(RESTORE, restore));
		}

		List<String> reported = steps.stream().map(StepPermission::getName).toList();
		List<GrantHint> grants = new ArrayList<>();
		if (!readDefinitions) {
			addGrant(grants, READ_DEFINITIONS, List.of(BACKUP, CLEAR, DROP, RESTORE),
					useAnd(snapshot.databaseName(), "GRANT VIEW DEFINITION TO " + bracket(snapshot.databaseUser()) + ";"),
					reported);
		}
		if (!readRows) {
			addGrant(grants, READ_ROWS, List.of(BACKUP),
					useAnd(snapshot.databaseName(), "ALTER ROLE db_datareader ADD MEMBER " + bracket(snapshot.databaseUser()) + ";"),
					reported);
		}
		if (!writeRows) {
			addGrant(grants, WRITE_ROWS, List.of(CLEAR, RESTORE),
					useAnd(snapshot.databaseName(), "ALTER ROLE db_datawriter ADD MEMBER " + bracket(snapshot.databaseUser()) + ";"),
					reported);
		}
		if (!changeObjects) {
			addGrant(grants, CHANGE_OBJECTS, List.of(DROP, RESTORE),
					useAnd(snapshot.databaseName(), "ALTER ROLE db_ddladmin ADD MEMBER " + bracket(snapshot.databaseUser()) + ";"),
					reported);
		}

		return DatasourcePermissionReport.builder()
				.databaseName(snapshot.databaseName())
				.databaseUser(snapshot.databaseUser())
				.steps(steps)
				.grants(grants)
				.build();
	}

	private static StepPermission step(String name, boolean allowed) {
		return StepPermission.builder().name(name).allowed(allowed).build();
	}

	private static void addGrant(List<GrantHint> grants, String capability, List<String> unlocks, String sql, List<String> reported) {
		List<String> relevant = unlocks.stream().filter(reported::contains).toList();
		if (relevant.isEmpty()) {
			return;
		}
		grants.add(GrantHint.builder().capability(capability).unlocks(relevant).sql(sql).build());
	}

	static String useAnd(String databaseName, String statement) {
		if (databaseName == null || databaseName.isBlank()) {
			return statement;
		}
		return "USE " + bracket(databaseName) + ";\n" + statement;
	}

	static String bracket(String identifier) {
		String value = (identifier == null || identifier.isBlank()) ? "unknown" : identifier;
		return "[" + value.replace("]", "]]") + "]";
	}
}
