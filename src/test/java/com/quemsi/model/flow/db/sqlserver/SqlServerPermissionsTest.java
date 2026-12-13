package com.quemsi.model.flow.db.sqlserver;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import org.junit.jupiter.api.Test;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.dto.DatasourcePermissionReport.GrantHint;
import com.quemsi.model.dto.DatasourcePermissionReport.StepPermission;
import com.quemsi.model.flow.db.sqlserver.SqlServerPermissions.Snapshot;

public class SqlServerPermissionsTest {

	@Test
	public void givenReaderWithoutViewDefinition_whenEvaluate_thenEveryStepBlocked() {
		DatasourcePermissionReport report = SqlServerPermissions.evaluate(reader(false), false);

		assertThat(stepNames(report), contains("Backup", "Clear", "Drop", "Restore"));
		assertThat(report.getSteps().stream().noneMatch(StepPermission::isAllowed), equalTo(true));
		assertThat(report.getGrants(), hasSize(3));
		assertThat(report.getGrants().get(0).getCapability(), equalTo(SqlServerPermissions.READ_DEFINITIONS));
		assertThat(report.getGrants().get(0).getSql(), equalTo("USE [sonar];\nGRANT VIEW DEFINITION TO [sonar];"));
		assertThat(report.getGrants().get(0).getUnlocks(), contains("Backup", "Clear", "Drop", "Restore"));
		assertThat(report.getGrants().get(1).getCapability(), equalTo(SqlServerPermissions.WRITE_ROWS));
		assertThat(report.getGrants().get(2).getCapability(), equalTo(SqlServerPermissions.CHANGE_OBJECTS));
	}

	@Test
	public void givenReaderWithViewDefinition_whenEvaluate_thenBackupOnly() {
		DatasourcePermissionReport report = SqlServerPermissions.evaluate(reader(true), false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(false));
		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants(), hasSize(2));
		assertThat(report.getGrants().get(0).getCapability(), equalTo(SqlServerPermissions.WRITE_ROWS));
		assertThat(report.getGrants().get(0).getUnlocks(), contains("Clear", "Restore"));
		assertThat(report.getGrants().get(1).getCapability(), equalTo(SqlServerPermissions.CHANGE_OBJECTS));
		assertThat(report.getGrants().get(1).getUnlocks(), contains("Drop", "Restore"));
	}

	@Test
	public void givenOwner_whenEvaluate_thenEveryStepAllowed() {
		Snapshot owner = new Snapshot("sonar", "dbo", true, false, false, false, false, false, false, false, false, false, true);
		DatasourcePermissionReport report = SqlServerPermissions.evaluate(owner, false);

		assertThat(report.getSteps().stream().allMatch(StepPermission::isAllowed), equalTo(true));
		assertThat(report.getGrants(), empty());
	}

	@Test
	public void givenReadOnly_whenEvaluate_thenWriteStepsOmitted() {
		DatasourcePermissionReport report = SqlServerPermissions.evaluate(reader(true), true);

		assertThat(stepNames(report), contains("Backup"));
		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(report.getGrants(), empty());
	}

	@Test
	public void givenReadOnlyWithoutDefinitions_whenEvaluate_thenGrantUnlocksBackupOnly() {
		DatasourcePermissionReport report = SqlServerPermissions.evaluate(reader(false), true);

		assertThat(stepNames(report), contains("Backup"));
		assertThat(report.getGrants(), hasSize(1));
		assertThat(report.getGrants().get(0).getUnlocks(), contains("Backup"));
	}

	@Test
	public void givenBracketInName_whenEvaluate_thenGrantSqlEscapesIt() {
		Snapshot named = new Snapshot("db]1", "so]nar", false, true, false, false, false, false, false, false, false, false, false);
		GrantHint grant = SqlServerPermissions.evaluate(named, false).getGrants().get(0);

		assertThat(grant.getSql(), equalTo("USE [db]]1];\nGRANT VIEW DEFINITION TO [so]]nar];"));
	}

	private static Snapshot reader(boolean definitionProbeOk) {
		return new Snapshot("sonar", "sonar", false, true, false, false, false, false, false, false, false, definitionProbeOk, definitionProbeOk);
	}

	private static java.util.List<String> stepNames(DatasourcePermissionReport report) {
		return report.getSteps().stream().map(StepPermission::getName).toList();
	}

	private static boolean allowed(DatasourcePermissionReport report, String name) {
		return report.getSteps().stream()
				.filter(step -> name.equals(step.getName()))
				.findFirst()
				.orElseThrow()
				.isAllowed();
	}
}
