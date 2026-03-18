package com.bvm.sshexporter;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

public class SshCommandExecutor {
    private static final Logger logger = LoggerFactory.getLogger(SshCommandExecutor.class);


    public String execute(String host, int port, String user, String pass, String command) throws JSchException, IOException {
        Session session = null;
        ChannelExec channel = null;
        String line;
        try {
            session = new JSch().getSession(user, host, port);
            session.setPassword(pass);
            session.setConfig("StrictHostKeyChecking", "no");
            session.connect();

            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(command);
            channel.setErrStream(System.err);
            InputStream in = channel.getInputStream();
            logger.debug("processing connection to {}@{}:{}", user, host, port);

            channel.connect();

            BufferedReader reader = new BufferedReader(new InputStreamReader(in));

            line = reader.readLine();
        } finally {
            if (channel != null) channel.disconnect();
            if (session != null) session.disconnect();
        }
    return line;
    }
}
