package com.quemsi.model.dto.agent.onapi;

import com.quemsi.model.dto.agent.AgentCommandSync;

import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
public class TestSftpDriveResult extends AgentCommandSync {
	private boolean success;
	private String message;
	private int errorCode;
	private String errorMessage;
	private String hostKeyFingerprint;

	@Builder
	public TestSftpDriveResult(Long agentId, Long correlationId, long timeoutMilis, boolean success, int errorCode,
			String message, String errorMessage, String hostKeyFingerprint) {
		super(TestSftpDriveResult.class.getSimpleName(), agentId, correlationId, timeoutMilis);
		this.success = success;
		this.errorCode = errorCode;
		this.message = message;
		this.errorMessage = errorMessage;
		this.hostKeyFingerprint = hostKeyFingerprint;
	}
}
