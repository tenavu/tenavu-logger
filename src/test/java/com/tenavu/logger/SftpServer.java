/*
 * An SFTP server for the MUnit suites, on Apache MINA SSHD: started once from a suite with a
 * DataWeave call, it serves a folder of the build with one user. Why: the SFTP connector needs a
 * real server, and an embedded one keeps the build self-contained.
 */
package com.tenavu.logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;

public final class SftpServer {

  private static SshServer server;

  private SftpServer() {
  }

  /** Starts the server on 127.0.0.1 at {@code port}, serving {@code root}; once per JVM. */
  public static synchronized String start(String port, String root, String user, String password)
      throws IOException {
    if (server == null) {
      Path folder = Files.createDirectories(Path.of(root));
      SshServer started = SshServer.setUpDefaultServer();
      started.setHost("127.0.0.1");
      started.setPort(Integer.parseInt(port));
      started.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
      started.setPasswordAuthenticator((name, secret, session) -> user.equals(name) && password.equals(secret));
      started.setSubsystemFactories(List.of(new SftpSubsystemFactory()));
      started.setFileSystemFactory(new VirtualFileSystemFactory(folder));
      started.start();
      server = started;
    }
    return String.valueOf(server.getPort());
  }
}
