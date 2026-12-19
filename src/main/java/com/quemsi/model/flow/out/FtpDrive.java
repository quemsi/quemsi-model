package com.quemsi.model.flow.out;

import com.quemsi.model.dto.FtpTlsMode;

import lombok.Data;

@Data
public class FtpDrive {
	private String name;
	private String host;
	private int port;
	private String username;
	private String password;
	private boolean passiveMode;
	private FtpTlsMode tlsMode;
	private String storageRoot;
	private Long capacity;
	private Long usedSize;
	private boolean useEnvVar;
}
