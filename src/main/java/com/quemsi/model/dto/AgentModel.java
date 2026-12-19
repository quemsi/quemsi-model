package com.quemsi.model.dto;

import java.io.Serializable;
import java.util.List;
import java.util.Set;

import lombok.Data;

@Data
public class AgentModel implements Serializable{
    private Long agentId;
    private List<Datasource> datasources;
    private List<Timer> timers;
    private List<AzureBlobDrive> azureBlobDrives;
    private List<AWSS3Drive> awsS3Drives;
    private List<SftpDrive> sftpDrives;
    private List<FtpDrive> ftpDrives;
    private List<LocalDrive> localDrives;
    private List<Storage> storages;
    private List<FlowDetail> flows;

    @Data
    public static class Storage implements Serializable{
        private Long id;
        private String name;
        private String title;
        private StorageType type;
        private int displayOrder;
        private String loc;
        private String rootPath;
        private String retentionPolicy;
        private long countLimit;
        private long sizeLimit;
        private long capacity;
        private long usedSize;
        private String fullPath;
        private boolean active;
    }
    @Data
    public static class LocalDrive implements Serializable {
        private Long id;
        private String name;
        private String title;
        private String storageRoot;
        private long capacity;
        private long usedSize;
        private boolean active;
    }
    @Data
    public static class Timer implements Serializable{
        private Long id;
        private String name;
        private String title;
        private String schedule;
        private boolean active;
    }
    @Data
    public static class Datasource implements Serializable{
        private Long id;
        private DatasourceType type;
        private String name;
        private String dbName;
        private Set<String> schemas;
        private String url;
        private String username;
        private String password;
        private boolean useEnvVar;
        private boolean readOnly;
        private boolean active;
    }

    @Data
    public static class AzureBlobDrive implements Serializable{
        private String name;
        private String accountName;
        private String accountKey;
        private String storageRoot;
	    private Long capacity;
        private Long usedSize;
        private boolean useEnvVar;
        private boolean active;
    }

    @Data
    public static class AWSS3Drive implements Serializable{
        private String name;
        private String accessKey;
        private String secretKey;
        private String region;
        private String bucketName;
        private String storageRoot;
        private Long capacity;
        private Long usedSize;
        private boolean useEnvVar;
        private boolean active;
    }

    @Data
    public static class SftpDrive implements Serializable{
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
        private boolean active;
    }

    @Data
    public static class FtpDrive implements Serializable{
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
        private boolean active;
    }
}
