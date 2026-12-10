package vn.edu.uet.cinema.config;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class VerificationMailConfigTest {
    @Test
    void smtpAdapterDeliversToLocalTestServer() throws Exception {
        try(var server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());var pool=Executors.newSingleThreadExecutor()) {
            server.setSoTimeout(10000);
            Future<String> received=pool.submit(()->{
                try(var socket=server.accept()) {
                    socket.setSoTimeout(10000);
                    var reader=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
                    var writer=new PrintWriter(socket.getOutputStream(),true,StandardCharsets.UTF_8);
                    writer.print("220 localhost SMTP\r\n");writer.flush();
                    var data=new StringBuilder();boolean inData=false;
                    for(String line;(line=reader.readLine())!=null;) {
                        if(inData) {
                            if(line.equals(".")) { inData=false;writer.print("250 queued\r\n"); }
                            else data.append(line).append('\n');
                        } else if(line.startsWith("DATA")) { inData=true;writer.print("354 send data\r\n"); }
                        else if(line.startsWith("QUIT")) { writer.print("221 bye\r\n");writer.flush();return data.toString(); }
                        else writer.print("250 OK\r\n");
                        writer.flush();
                    }
                    return data.toString();
                }
            });
            var smtp=new JavaMailSenderImpl();smtp.setHost(server.getInetAddress().getHostAddress());smtp.setPort(server.getLocalPort());
            var sender=new VerificationMailConfig().verificationMailSender("smtp","sender@example.com",smtp);
            sender.send("recipient@example.com","local-test-verification-token");
            assertThat(received.get(10,TimeUnit.SECONDS)).contains("recipient@example.com","local-test-verification-token","Verify your Cinema email");
        }
    }
}
