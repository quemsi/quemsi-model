package com.quemsi.model.flow;

/**
 * Spring bean ids for agent-registered objects. Logical names may match across
 * kinds; the id keeps each kind in its own slot in the application context.
 */
public final class AgentBeanNames {
	private AgentBeanNames() {
	}

	public static String timer(String name) {
		return id("timer", name);
	}

	public static String datasource(String name) {
		return id("datasource", name);
	}

	public static String drive(String name) {
		return id("drive", name);
	}

	public static String localDrive(String name) {
		return id("drive", name == null ? null : "local:" + name);
	}

	public static String storage(String name) {
		return id("storage", name);
	}

	private static String id(String kind, String name) {
		return name == null ? null : kind + ":" + name;
	}
}
