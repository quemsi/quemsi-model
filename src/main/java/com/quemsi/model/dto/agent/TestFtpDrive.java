package com.quemsi.model.dto.agent;

import com.quemsi.model.dto.FtpTlsMode;

import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class TestFtpDrive extends AgentCommandSync {
	private String host;
	private int port;
	private String username;
	private String password;
	private boolean passiveMode;
	private FtpTlsMode tlsMode;
	private String storageRoot;
	private boolean useEnvVar;

	public TestFtpDrive() {
		super(TestFtpDrive.class.getSimpleName(), null, null, -1L);
	}

	@Builder
	public TestFtpDrive(Long agentId, Long correlationId, long timeoutMilis, String host, int port, String username,
			String password, boolean passiveMode, FtpTlsMode tlsMode, String storageRoot, boolean useEnvVar) {
		super(TestFtpDrive.class.getSimpleName(), agentId, correlationId, timeoutMilis);
		this.host = host;
		this.port = port;
		this.username = username;
		this.password = password;
		this.passiveMode = passiveMode;
		this.tlsMode = tlsMode;
		this.storageRoot = storageRoot;
		this.useEnvVar = useEnvVar;
	}
}
