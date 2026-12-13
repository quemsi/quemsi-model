package com.quemsi.model.flow.db.oracle;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.quemsi.model.dto.DatasourcePermissionReport;

public class OraclePermissionsTest {

	@Test
	public void givenSchemaUserWithCreatePrivileges_whenEvaluate_thenEveryStepAllowed() {
		DatasourcePermissionReport report = OraclePermissions.evaluate(
				"HR", Set.of("CREATE TABLE", "CREATE VIEW", "CREATE SEQUENCE", "CREATE PROCEDURE"), List.of("HR"), false);

		assertThat(report.getSteps().stream().allMatch(step -> step.isAllowed()), equalTo(true));
		assertThat(report.getGrants(), empty());
	}

	@Test
	public void givenSchemaUserWithoutCreateTable_whenEvaluate_thenBackupAndClearOnly() {
		DatasourcePermissionReport report = OraclePermissions.evaluate(
				"HR", Set.of("CREATE VIEW", "CREATE SEQUENCE", "CREATE PROCEDURE"), List.of("HR"), false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(true));
		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT CREATE TABLE TO \"HR\";"));
		assertThat(report.getGrants().get(0).getSql(), not(containsString("CREATE VIEW")));
	}

	@Test
	public void givenOtherSchemaWithoutSelectAny_whenEvaluate_thenBackupBlocked() {
		DatasourcePermissionReport report = OraclePermissions.evaluate("HR", Set.of(), List.of("SH"), false);

		assertThat(allowed(report, "Backup"), equalTo(false));
		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT SELECT ANY TABLE TO \"HR\";"));
	}

	@Test
	public void givenSelectAnyTableOnly_whenEvaluate_thenBackupOnly() {
		DatasourcePermissionReport report = OraclePermissions.evaluate("HR", Set.of("SELECT ANY TABLE"), List.of("SH"), false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(false));
		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().stream().anyMatch(grant -> grant.getSql().contains("SELECT ANY TABLE")), equalTo(false));
	}

	@Test
	public void givenQuoteInUser_whenEvaluate_thenGrantSqlEscapesIt() {
		DatasourcePermissionReport report = OraclePermissions.evaluate("HR\"SYS", Set.of(), List.of("HR\"SYS"), false);

		assertThat(report.getGrants().get(0).getSql(), containsString("TO \"HR\"\"SYS\";"));
	}

	private static boolean allowed(DatasourcePermissionReport report, String name) {
		return report.getSteps().stream().filter(step -> name.equals(step.getName())).findFirst().orElseThrow().isAllowed();
	}
}
