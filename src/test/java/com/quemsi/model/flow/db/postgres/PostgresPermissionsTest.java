package com.quemsi.model.flow.db.postgres;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.dto.DatasourcePermissionReport.StepPermission;
import com.quemsi.model.flow.db.FlowStepPermissions;
import com.quemsi.model.flow.db.postgres.PostgresPermissions.SchemaAccess;
import com.quemsi.model.flow.db.postgres.PostgresPermissions.Snapshot;

public class PostgresPermissionsTest {

	@Test
	public void givenSuperuser_whenEvaluate_thenEveryStepAllowed() {
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot(false, false, false, false, true, List.of()), false);

		assertThat(report.getSteps().stream().allMatch(StepPermission::isAllowed), equalTo(true));
		assertThat(report.getGrants(), empty());
	}

	@Test
	public void givenUsageAndSelect_whenEvaluate_thenBackupOnly() {
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot(true, true, false, false, false, List.of()), false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(false));
		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().stream().map(grant -> grant.getCapability()).toList(),
				contains(FlowStepPermissions.WRITE_ROWS, FlowStepPermissions.CHANGE_OBJECTS));
	}

	@Test
	public void givenMissingUsage_whenEvaluate_thenEveryStepBlocked() {
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot(false, true, true, true, false, List.of()), false);

		assertThat(report.getSteps().stream().noneMatch(StepPermission::isAllowed), equalTo(true));
		assertThat(report.getGrants(), org.hamcrest.Matchers.hasSize(1));
		assertThat(report.getGrants().get(0).getCapability(), equalTo(FlowStepPermissions.READ_DEFINITIONS));
		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT USAGE ON SCHEMA \"public\" TO \"readonly_user\";"));
		assertThat(report.getGrants().get(0).getUnlocks(), contains("Backup", "Clear", "Drop", "Restore"));
	}

	@Test
	public void givenMissingCreate_whenEvaluate_thenDropAndRestoreBlocked() {
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot(true, true, true, false, false, List.of()), false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(true));
		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT CREATE ON SCHEMA \"public\" TO \"readonly_user\";"));
	}

	@Test
	public void givenUnownedTable_whenEvaluate_thenDropAndRestoreNeedOwnerMembership() {
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot(true, true, true, true, false, List.of("table_owner")), false);

		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT \"table_owner\" TO \"readonly_user\";"));
	}

	@Test
	public void givenReadOnly_whenEvaluate_thenWriteStepsOmitted() {
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot(true, true, false, false, false, List.of()), true);

		assertThat(report.getSteps().stream().map(StepPermission::getName).toList(), contains("Backup"));
		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(report.getGrants(), empty());
	}

	@Test
	public void givenQuoteInName_whenEvaluate_thenGrantSqlEscapesIt() {
		SchemaAccess schema = new SchemaAccess("db\"1", true, false, true, true, true);
		Snapshot snapshot = new Snapshot("demo", "so\"nar", false, List.of(schema), List.of());
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot, false);

		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT USAGE ON SCHEMA \"db\"\"1\" TO \"so\"\"nar\";"));
	}

	@Test
	public void givenMissingSchema_whenEvaluate_thenNoteAndNoUsageGrant() {
		SchemaAccess schema = new SchemaAccess("missing", false, false, false, false, false);
		Snapshot snapshot = new Snapshot("demo", "readonly_user", false, List.of(schema), List.of());
		DatasourcePermissionReport report = PostgresPermissions.evaluate(snapshot, false);

		assertThat(report.getNote(), equalTo("Schema \"missing\" was not found."));
		assertThat(report.getGrants(), empty());
		assertThat(report.getSteps().stream().noneMatch(StepPermission::isAllowed), equalTo(true));
	}

	private static Snapshot snapshot(boolean usage, boolean select, boolean write, boolean create, boolean superuser, List<String> owners) {
		return new Snapshot("demo", "readonly_user", superuser, List.of(new SchemaAccess("public", true, usage, select, write, create)), owners);
	}

	private static boolean allowed(DatasourcePermissionReport report, String name) {
		return report.getSteps().stream().filter(step -> name.equals(step.getName())).findFirst().orElseThrow().isAllowed();
	}

	@Test
	public void givenSuperuser_whenSchemaExists_thenNoteStaysEmpty() {
		assertThat(PostgresPermissions.evaluate(snapshot(true, true, true, true, true, List.of()), false).getNote(), nullValue());
	}
}
