package com.quemsi.model.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Which flow steps a datasource login can run, and the grants that would unlock the rest.
 * A note means the permission probe itself could not finish; the connection test can still succeed.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DatasourcePermissionReport implements Serializable {
	private String databaseName;
	private String databaseUser;
	private String note;
	@Builder.Default
	private List<StepPermission> steps = new ArrayList<>();
	@Builder.Default
	private List<GrantHint> grants = new ArrayList<>();

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder
	public static class StepPermission implements Serializable {
		private String name;
		private boolean allowed;
	}

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	@Builder
	public static class GrantHint implements Serializable {
		private String capability;
		private List<String> unlocks;
		private String sql;
	}
}
