package com.quemsi.model.flow.db;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

public class JdbcPoolsTest {

	private HikariDataSource pool;

	@AfterEach
	public void closePool() {
		if (pool != null && !pool.isClosed()) {
			pool.close();
		}
	}

	@Test
	public void retainIfCurrent_keepsPoolWhenSettingsMatch() {
		pool = openPool("jdbc:postgresql://localhost:5433/sonarqube", "sonar", "secret");

		HikariDataSource kept = JdbcPools.retainIfCurrent(pool, "local-sonarqube-demo",
				"jdbc:postgresql://localhost:5433/sonarqube", "sonar", "secret");

		assertThat(kept, sameInstance(pool));
		assertThat(pool.isClosed(), equalTo(false));
	}

	@Test
	public void retainIfCurrent_closesPoolWhenUrlChanges() {
		pool = openPool("jdbc:postgresql://localhost:5433/sonarqube", "sonar", "secret");

		HikariDataSource kept = JdbcPools.retainIfCurrent(pool, "local-sonarqube-demo",
				"jdbc:postgresql://localhost:5432/sonarqube", "sonar", "secret");

		assertThat(kept, nullValue());
		assertThat(pool.isClosed(), equalTo(true));
	}

	@Test
	public void retainIfCurrent_closesPoolWhenCredentialsChange() {
		pool = openPool("jdbc:postgresql://localhost:5432/sonarqube", "sonar", "secret");

		HikariDataSource kept = JdbcPools.retainIfCurrent(pool, "local-sonarqube-demo",
				"jdbc:postgresql://localhost:5432/sonarqube", "sonar", "rotated");

		assertThat(kept, nullValue());
		assertThat(pool.isClosed(), equalTo(true));
	}

	@Test
	public void retainIfCurrent_returnsNullWhenPoolAlreadyClosed() {
		pool = openPool("jdbc:postgresql://localhost:5432/sonarqube", "sonar", "secret");
		pool.close();

		HikariDataSource kept = JdbcPools.retainIfCurrent(pool, "local-sonarqube-demo",
				"jdbc:postgresql://localhost:5432/sonarqube", "sonar", "secret");

		assertThat(kept, nullValue());
	}

	private static HikariDataSource openPool(String url, String username, String password) {
		HikariConfig config = new HikariConfig();
		config.setJdbcUrl(url);
		config.setUsername(username);
		config.setPassword(password);
		config.setMinimumIdle(0);
		config.setMaximumPoolSize(1);
		config.setInitializationFailTimeout(-1);
		config.setPoolName("JdbcPoolsTest-" + System.nanoTime());
		return new HikariDataSource(config);
	}
}
