package com.quemsi.model.flow.db.sqlserver;

import java.util.LinkedHashMap;
import java.util.Map;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.flow.db.FlowStepPermissions;

/**
 * Maps a SQL Server permission snapshot to Backup, Clear, Drop, and Restore.
 * The definition probe is authoritative: a denied catalog query blocks every step that reads the model.
 */
public final class SqlServerPermissions {
	public static final String BACKUP = FlowStepPermissions.BACKUP;
	public static final String CLEAR = FlowStepPermissions.CLEAR;
	public static final String DROP = FlowStepPermissions.DROP;
	public static final String RESTORE = FlowStepPermissions.RESTORE;

	public static final String READ_ROWS = FlowStepPermissions.READ_ROWS;
	public static final String READ_DEFINITIONS = FlowStepPermissions.READ_DEFINITIONS;
	public static final String WRITE_ROWS = FlowStepPermissions.WRITE_ROWS;
	public static final String CHANGE_OBJECTS = FlowStepPermissions.CHANGE_OBJECTS;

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

		Map<String, String> grants = new LinkedHashMap<>();
		if (!readDefinitions) {
			grants.put(READ_DEFINITIONS, useAnd(snapshot.databaseName(), "GRANT VIEW DEFINITION TO " + bracket(snapshot.databaseUser()) + ";"));
		}
		if (!readRows) {
			grants.put(READ_ROWS, useAnd(snapshot.databaseName(), "ALTER ROLE db_datareader ADD MEMBER " + bracket(snapshot.databaseUser()) + ";"));
		}
		if (!writeRows) {
			grants.put(WRITE_ROWS, useAnd(snapshot.databaseName(), "ALTER ROLE db_datawriter ADD MEMBER " + bracket(snapshot.databaseUser()) + ";"));
		}
		if (!changeObjects) {
			grants.put(CHANGE_OBJECTS, useAnd(snapshot.databaseName(), "ALTER ROLE db_ddladmin ADD MEMBER " + bracket(snapshot.databaseUser()) + ";"));
		}
		return FlowStepPermissions.report(
				snapshot.databaseName(), snapshot.databaseUser(), readOnly,
				readRows, readDefinitions, writeRows, changeObjects, grants);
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
