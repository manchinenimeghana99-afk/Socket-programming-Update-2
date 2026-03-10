import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class Server {

    private static final String SERVER_IP = "0.0.0.0";
    private static final int PORT = 1234;

    // Directory: name -> ClientHandler
    private static final ConcurrentHashMap<String, ClientHandler> clients = new ConcurrentHashMap<>();

    public static void main(String[] args) {
        try (ServerSocket serverSocket = new ServerSocket()) {
            serverSocket.bind(new InetSocketAddress(SERVER_IP, PORT));

            System.out.println("Server started on " + SERVER_IP + ":" + PORT);
            System.out.println("Commands: LIST | KICK <name> | BCAST <msg> | MSG <name> <msg>");

            new Thread(Server::consoleLoop, "ServerConsole").start();

            while (true) {
                Socket socket = serverSocket.accept();
                new ClientHandler(socket).start();
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    // ---------------- SERVER CONSOLE ----------------
    private static void consoleLoop() {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(System.in))) {
            String line;

            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (line.equalsIgnoreCase("LIST")) {
                    printDirectory();
                } else if (line.toUpperCase().startsWith("KICK ")) {
                    String name = line.substring(5).trim();
                    forceCloseClient(name, "Kicked by server");
                } else if (line.toUpperCase().startsWith("BCAST ")) {
                    String msg = line.substring(6).trim();
                    broadcast("SERVER", msg);
                } else if (line.toUpperCase().startsWith("MSG ")) {
                    String rest = line.substring(4).trim();
                    int sp = rest.indexOf(' ');
                    if (sp == -1) {
                        System.out.println("Usage: MSG <name> <msg>");
                        continue;
                    }
                    String to = rest.substring(0, sp).trim();
                    String msg = rest.substring(sp + 1).trim();
                    sendPrivate("SERVER", to, msg);
                } else {
                    System.out.println("Unknown. Use LIST / KICK / BCAST / MSG");
                }
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void printDirectory() {
        System.out.println("---- Client Directory ----");
        if (clients.isEmpty()) {
            System.out.println("(none)");
        } else {
            for (Map.Entry<String, ClientHandler> e : clients.entrySet()) {
                ClientHandler h = e.getValue();
                System.out.println("Name=" + h.clientName +
                        " | IP=" + h.clientIP +
                        " | Thread=" + h.getName());
            }
        }
        System.out.println("--------------------------");
    }

    // ---------------- DIRECTORY UPDATE ----------------
    private static void sendClientListToAll() {
        String list = String.join(",", clients.keySet());
        for (ClientHandler h : clients.values()) {
            h.send("CLIENT_LIST|" + list);
        }
    }

    // ---------------- MESSAGING ----------------
    private static void broadcast(String from, String msg) {
        for (ClientHandler h : clients.values()) {
            h.send("BCAST_FROM|" + from + "|" + msg);
        }
    }

    private static void sendPrivate(String from, String to, String msg) {
        ClientHandler target = clients.get(to);
        if (target == null) {
            ClientHandler sender = clients.get(from);
            if (sender != null) sender.send("INFO|User not found: " + to);
            return;
        }
        target.send("PRIVATE_FROM|" + from + "|" + msg);
    }

    private static void forceCloseClient(String name, String reason) {
        ClientHandler h = clients.get(name);
        if (h == null) {
            System.out.println("No such client: " + name);
            return;
        }
        h.send("KICK|" + reason);
        h.closeSocket();
    }

    // ---------------- CLIENT HANDLER THREAD ----------------
    static class ClientHandler extends Thread {
        private final Socket socket;
        private BufferedReader in;
        private PrintWriter out;

        private String clientName;
        private final String clientIP;

        ClientHandler(Socket socket) {
            this.socket = socket;
            this.clientIP = socket.getInetAddress().getHostAddress();
            setName("ClientThread-" + getId());
        }

        @Override
        public void run() {
            try {
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                out = new PrintWriter(socket.getOutputStream(), true);

                // Handshake: HELLO|name
                String hello = in.readLine();
                if (hello == null || !hello.startsWith("HELLO|")) {
                    send("INFO|First message must be HELLO|<name>");
                    closeSocket();
                    return;
                }

                String name = hello.substring(6).trim();
                if (name.isEmpty() || clients.containsKey(name)) {
                    send("INFO|Invalid or duplicate name.");
                    closeSocket();
                    return;
                }

                clientName = name;
                clients.put(clientName, this);

                System.out.println("Connected: " + clientName +
                        " | IP=" + clientIP +
                        " | Thread=" + getName());

                sendClientListToAll();

                String line;
                while ((line = in.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;

                    // Client asks list
                    if (line.equalsIgnoreCase("LIST")) {
                        send("CLIENT_LIST|" + String.join(",", clients.keySet()));
                        continue;
                    }

                    // Client exit
                    if (line.equalsIgnoreCase("EXIT")) {
                        send("INFO|Bye");
                        closeSocket();
                        break;
                    }

                    // Client to server message: SERVER<message>
                    if (line.toUpperCase().startsWith("SERVER<") && line.endsWith(">")) {
                        String msg = line.substring(7, line.length() - 1).trim();

                        System.out.println("Message from " + clientName + " to SERVER: " + msg);
                        send("INFO|Server received your message: " + msg);
                        continue;
                    }

                    // Broadcast request: BCAST<message>
                    if (line.toUpperCase().startsWith("BCAST<") && line.endsWith(">")) {
                        String msg = line.substring(6, line.length() - 1).trim();
                        broadcast(clientName, msg);
                        continue;
                    }

                    // Private message: MSG<name><message>
                    if (line.toUpperCase().startsWith("MSG<") && line.endsWith(">")) {
                        int firstClose = line.indexOf('>');
                        int secondOpen = line.indexOf('<', firstClose + 1);

                        if (firstClose == -1 || secondOpen == -1) {
                            send("INFO|Usage: MSG<name><message>");
                            continue;
                        }

                        String to = line.substring(4, firstClose).trim();
                        String msg = line.substring(secondOpen + 1, line.length() - 1).trim();
                        sendPrivate(clientName, to, msg);
                        continue;
                    }

                    send("INFO|Unknown command. Use LIST, SERVER<msg>, MSG<name><msg>, BCAST<msg>, EXIT");
                }

            } catch (IOException ignored) {
            } finally {
                cleanup();
            }
        }

        void send(String msg) {
            if (out != null) out.println(msg);
        }

        void closeSocket() {
            try {
                socket.close();
            } catch (IOException ignored) {}
        }

        private void cleanup() {
            if (clientName != null && clients.remove(clientName) != null) {
                System.out.println("Disconnected: " + clientName);
                sendClientListToAll();
            }
        }
    }
}