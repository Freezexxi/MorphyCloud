package Command;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

import morphy.runner.SaveInfoFile;

public class MorphyAgent extends MorphyRequester {
	public static String toolName = "Morphy Agent"; 
	public static String version = " Version 1.0, 1 Oct. 2022.";
	public static int MorphyPort = 6129;
	private static Scanner in;
	private static PrintWriter out; 
	private static ServerSocket myServer;
	private MorphyParser myParser;
	private SaveInfoFile errorLogFile;
	public void run() {
		//Landing message
		System.out.println("Welcome to "+toolName + version);
		//Start the log file
		errorLogFile = new SaveInfoFile("err.txt");
		// create a server socket to receive commands 
		try {
			myServer = new ServerSocket(MorphyPort);
		} catch (IOException e) {
			System.out.println("Morphy Agent >> Error: Failed to start. Check if Morphy Agent alreadyed exists on this machine.");
			e.printStackTrace();
			return;
		}
		while (true){
			Socket mySocket;
			try {
				mySocket = myServer.accept();
				in = new Scanner(mySocket.getInputStream());
				out = new PrintWriter(mySocket.getOutputStream());
			} catch (IOException e) {
				System.out.println("Morphy Agent >> Error: failed to connect. Reason: "+ e.getMessage());
				continue;
			}
			String command = in.next();
			System.out.println("Morphy Agent >> "+ command);
			if (myParser == null) {
				myParser = new MorphyParser(this);
			};
			if (command.startsWith("uploadFile")) {
				messageAdd("Morphy Agent >> Received command to upload file.");
				String line = "";
				lineBuffer = new ArrayList<String>();
				while (in.hasNext()) {
					line = in.nextLine();
					if (line.equals("")) {
						continue;
					};
					if (line.equals("EndOfFile")) {
						break;
					}else {
						lineBuffer.add(line);
					}
				}
				messageAdd("Morphy Agent >> Receiving data finished.");
			}
			myParser.execCommand(command);
			out.println("MorphyResponseEnd");
			out.flush();
			out.close();
			in.close();
			try {
				mySocket.close();
			} catch (IOException e) {
				messageAdd("Morphy Agent >> Error: failed to close connection. Reason: "+ e.getMessage());
				continue;
			}
		}
	}
	
	@Override
	public void messageAdd(String msg) {
		out.println(msg);
		out.flush();
		System.out.println(msg);
	}
	
	@Override
	public void errorMessageAdd(String msg) {
//		out.println("Error :"+ msg);
//		out.flush();
//		System.out.println("Error :"+ msg);
		errorLogFile.saveData(msg);
	}

}
