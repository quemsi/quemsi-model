package com.quemsi.model.dto.agent;

import com.quemsi.model.dto.SftpAuthType;

import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class TestSftpDrive extends AgentCommandSync {
	private String host;
	private int port;
	private String username;
	private SftpAuthType authType;
	private String password;
	private String privateKey;
	private String passphrase;
	private String hostKeyFingerprint;
	private String storageRoot;
	private boolean useEnvVar;

	public TestSftpDrive() {
		super(TestSftpDrive.class.getSimpleName(), null, null, -1L);
	}

	@Builder
	public TestSftpDrive(Long agentId, Long correlationId, long timeoutMilis, String host, int port, String username,
			SftpAuthType authType, String password, String privateKey, String passphrase, String hostKeyFingerprint,
			String storageRoot, boolean useEnvVar) {
		super(TestSftpDrive.class.getSimpleName(), agentId, correlationId, timeoutMilis);
		this.host = host;
		this.port = port;
		this.username = username;
		this.authType = authType;
		this.password = password;
		this.privateKey = privateKey;
		this.passphrase = passphrase;
		this.hostKeyFingerprint = hostKeyFingerprint;
		this.storageRoot = storageRoot;
		this.useEnvVar = useEnvVar;
	}
}
