import java.io.*;
import java.net.*;
import java.util.Scanner;

public class Client {

    private static final String SERVER_IP = "172.16.41.148";
    private static final int PORT = 1234;

    public static void main(String[] args) {

        Scanner scanner = new Scanner(System.in);

        try {
            Socket socket = new Socket(SERVER_IP, PORT);

            BufferedReader serverInput =
                    new BufferedReader(new InputStreamReader(socket.getInputStream()));

            PrintWriter serverOutput =
                    new PrintWriter(socket.getOutputStream(), true);

            System.out.print("Enter your name: ");
            String name = scanner.nextLine().trim();

            serverOutput.println("HELLO|" + name);

            Thread receiveThread = new Thread(() -> {
                try {
                    String message;

                    while ((message = serverInput.readLine()) != null) {

                        if (message.startsWith("CLIENT_LIST|")) {
                            String list = message.substring("CLIENT_LIST|".length()).trim();

                            System.out.println();
                            System.out.println("Connected Clients");
                            System.out.println("-----------------");

                            if (list.isEmpty()) {
                                System.out.println("(none)");
                            } else {
                                String[] clients = list.split(",");
                                for (int i = 0; i < clients.length; i++) {
                                    System.out.println((i + 1) + ". " + clients[i].trim());
                                }
                            }
                            System.out.println();
                        }

                        else if (message.startsWith("PRIVATE_FROM|")) {
                            String[] parts = message.split("\\|", 3);
                            if (parts.length == 3) {
                                System.out.println("Private from " + parts[1] + ": " + parts[2]);
                            }
                        }

                        else if (message.startsWith("BCAST_FROM|")) {
                            String[] parts = message.split("\\|", 3);
                            if (parts.length == 3) {
                                System.out.println("Broadcast from " + parts[1] + ": " + parts[2]);
                            }
                        }

                        else if (message.startsWith("INFO|")) {
                            System.out.println(message.substring(5));
                        }

                        else if (message.startsWith("KICK|")) {
                            System.out.println("Disconnected: " + message.substring(5));
                            System.exit(0);
                        }

                        else {
                            System.out.println(message);
                        }
                    }

                } catch (IOException e) {
                    System.out.println("Disconnected from server.");
                }
            });

            receiveThread.start();

            System.out.println();
            System.out.println("Commands:");
            System.out.println("LIST");
            System.out.println("SERVER<message>");
            System.out.println("MSG<name><message>");
            System.out.println("BCAST<message>");
            System.out.println("EXIT");
            System.out.println();

            while (true) {
                String input = scanner.nextLine().trim();

                if (input.isEmpty()) {
                    continue;
                }

                serverOutput.println(input);

                if (input.equalsIgnoreCase("EXIT")) {
                    break;
                }
            }

            socket.close();

        } catch (IOException e) {
            System.out.println("Cannot connect to server.");
        }

        scanner.close();
    }
}