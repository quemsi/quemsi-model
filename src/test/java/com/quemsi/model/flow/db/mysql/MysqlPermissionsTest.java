package com.quemsi.model.flow.db.mysql;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.quemsi.model.dto.DatasourcePermissionReport;
import com.quemsi.model.flow.db.FlowStepPermissions;

public class MysqlPermissionsTest {

	@Test
	public void givenAllPrivileges_whenEvaluate_thenEveryStepAllowed() {
		List<String> grants = List.of("GRANT ALL PRIVILEGES ON *.* TO `root`@`localhost` WITH GRANT OPTION");
		DatasourcePermissionReport report = MysqlPermissions.evaluate("app", "root@localhost", grants, true, false);

		assertThat(report.getSteps().stream().allMatch(step -> step.isAllowed()), equalTo(true));
		assertThat(report.getGrants().isEmpty(), equalTo(true));
	}

	@Test
	public void givenSelectOnSchemaAndNoViews_whenEvaluate_thenBackupOnly() {
		List<String> grants = List.of("GRANT SELECT ON `app`.* TO `readonly_user`@`%`");
		DatasourcePermissionReport report = MysqlPermissions.evaluate("app", "readonly_user@%", grants, false, false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(false));
		assertThat(allowed(report, "Drop"), equalTo(false));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().stream().anyMatch(grant -> grant.getSql().contains("SHOW VIEW")), equalTo(false));
	}

	@Test
	public void givenViewsWithoutShowView_whenEvaluate_thenBackupAsksForShowView() {
		List<String> grants = List.of(
				"GRANT SELECT, INSERT, DELETE, CREATE, DROP, ALTER, INDEX ON `app`.* TO `readonly_user`@`%`");
		DatasourcePermissionReport report = MysqlPermissions.evaluate("app", "readonly_user@%", grants, true, false);

		assertThat(allowed(report, "Backup"), equalTo(false));
		assertThat(report.getGrants().stream().map(grant -> grant.getCapability()).toList(),
				hasItem(FlowStepPermissions.READ_DEFINITIONS));
		assertThat(report.getGrants().get(0).getSql(), equalTo("GRANT SHOW VIEW ON `app`.* TO `readonly_user`@`%`;"));
	}

	@Test
	public void givenMissingInsertAndDelete_whenEvaluate_thenClearAndRestoreBlocked() {
		List<String> grants = List.of(
				"GRANT SELECT, SHOW VIEW, CREATE, DROP, ALTER, INDEX ON `app`.* TO `readonly_user`@`%`");
		DatasourcePermissionReport report = MysqlPermissions.evaluate("app", "readonly_user@%", grants, true, false);

		assertThat(allowed(report, "Backup"), equalTo(true));
		assertThat(allowed(report, "Clear"), equalTo(false));
		assertThat(allowed(report, "Drop"), equalTo(true));
		assertThat(allowed(report, "Restore"), equalTo(false));
		assertThat(report.getGrants().get(0).getSql(), containsString("GRANT INSERT, DELETE ON `app`.*"));
	}

	@Test
	public void givenTableLevelSelect_whenCovers_thenSchemaWideSelectIsMissing() {
		List<String> grants = List.of("GRANT SELECT ON `app`.`orders` TO `readonly_user`@`%`");

		assertThat(MysqlPermissions.covers(grants, "app", "SELECT"), equalTo(false));
	}

	@Test
	public void givenBacktickInDatabase_whenEvaluate_thenGrantSqlEscapesIt() {
		DatasourcePermissionReport report = MysqlPermissions.evaluate("app`db", "so`nar@%", List.of(), false, false);

		assertThat(report.getGrants().get(0).getSql(), containsString("GRANT SELECT ON `app``db`.* TO `so``nar`@`%`;"));
	}

	private static boolean allowed(DatasourcePermissionReport report, String name) {
		return report.getSteps().stream().filter(step -> name.equals(step.getName())).findFirst().orElseThrow().isAllowed();
	}
}
