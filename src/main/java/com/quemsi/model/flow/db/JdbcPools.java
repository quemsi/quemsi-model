package com.quemsi.model.flow.db;

import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.zaxxer.hikari.HikariDataSource;

/**
 * Keeps a Hikari pool only while it still matches the datasource URL and credentials.
 * Agent model updates change those fields on the existing factory; the pool must be
 * closed or later reads and restores keep using the previous database.
 */
public final class JdbcPools {
	private static final Logger log = LoggerFactory.getLogger(JdbcPools.class);

	private JdbcPools() {
	}

	/**
	 * @return the current pool when it was opened with these settings, otherwise {@code null}
	 *         after closing a pool that no longer matches
	 */
	public static HikariDataSource retainIfCurrent(HikariDataSource current, String name, String url, String username,
			String password) {
		if (current == null || current.isClosed()) {
			return null;
		}
		if (Objects.equals(current.getJdbcUrl(), url)
				&& Objects.equals(current.getUsername(), username)
				&& Objects.equals(current.getPassword(), password)) {
			return current;
		}
		log.info("Closing datasource pool {} because connection settings changed", name);
		current.close();
		return null;
	}
}
