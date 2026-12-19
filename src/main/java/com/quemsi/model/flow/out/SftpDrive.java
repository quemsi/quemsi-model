package com.quemsi.model.flow.out;

import com.quemsi.model.dto.SftpAuthType;

import lombok.Data;

@Data
public class SftpDrive {
	private String name;
	private String host;
	private int port;
	private String username;
	private SftpAuthType authType;
	private String password;
	private String privateKey;
	private String passphrase;
	private String hostKeyFingerprint;
	private String storageRoot;
	private Long capacity;
	private Long usedSize;
	private boolean useEnvVar;
}
