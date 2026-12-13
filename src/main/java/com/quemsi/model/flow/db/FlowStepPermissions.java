package com.quemsi.model.flow.db;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.dto.DatasourcePermissionReport.GrantHint;
import com.quemsi.model.dto.DatasourcePermissionReport.StepPermission;

/**
 * Turns the four capabilities every engine probes into Backup, Clear, Drop, and Restore.
 * Callers pass grant SQL only for capabilities that are missing. A read-only datasource reports Backup only,
 * and grants whose steps are omitted are left out.
 */
public final class FlowStepPermissions {
	public static final String BACKUP = "Backup";
	public static final String CLEAR = "Clear";
	public static final String DROP = "Drop";
	public static final String RESTORE = "Restore";

	public static final String READ_ROWS = "READ_ROWS";
	public static final String READ_DEFINITIONS = "READ_DEFINITIONS";
	public static final String WRITE_ROWS = "WRITE_ROWS";
	public static final String CHANGE_OBJECTS = "CHANGE_OBJECTS";

	private static final List<String> DEFINITION_STEPS = List.of(BACKUP, CLEAR, DROP, RESTORE);
	private static final List<String> READ_STEPS = List.of(BACKUP);
	private static final List<String> WRITE_STEPS = List.of(CLEAR, RESTORE);
	private static final List<String> CHANGE_STEPS = List.of(DROP, RESTORE);

	private FlowStepPermissions() {
	}

	public static DatasourcePermissionReport report(
			String databaseName,
			String databaseUser,
			boolean readOnly,
			boolean readRows,
			boolean readDefinitions,
			boolean writeRows,
			boolean changeObjects,
			Map<String, String> grantSqlByCapability) {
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
		addGrant(grants, READ_DEFINITIONS, readDefinitions, DEFINITION_STEPS, grantSqlByCapability, reported);
		addGrant(grants, READ_ROWS, readRows, READ_STEPS, grantSqlByCapability, reported);
		addGrant(grants, WRITE_ROWS, writeRows, WRITE_STEPS, grantSqlByCapability, reported);
		addGrant(grants, CHANGE_OBJECTS, changeObjects, CHANGE_STEPS, grantSqlByCapability, reported);

		return DatasourcePermissionReport.builder()
				.databaseName(databaseName)
				.databaseUser(databaseUser)
				.steps(steps)
				.grants(grants)
				.build();
	}

	private static StepPermission step(String name, boolean allowed) {
		return StepPermission.builder().name(name).allowed(allowed).build();
	}

	private static void addGrant(
			List<GrantHint> grants,
			String capability,
			boolean held,
			List<String> unlocks,
			Map<String, String> grantSqlByCapability,
			List<String> reported) {
		if (held || grantSqlByCapability == null) {
			return;
		}
		String sql = grantSqlByCapability.get(capability);
		if (sql == null || sql.isBlank()) {
			return;
		}
		List<String> relevant = unlocks.stream().filter(reported::contains).toList();
		if (relevant.isEmpty()) {
			return;
		}
		grants.add(GrantHint.builder().capability(capability).unlocks(relevant).sql(sql).build());
	}
}
