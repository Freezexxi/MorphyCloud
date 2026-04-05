package Command;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.Scanner;

public class DisplayResponse extends Thread {
	
	private String targetIP="";
	private MessageWindow mw;
	public boolean receiving = false; 
	private Scanner in;
	public DisplayResponse(String IPAddress) {
		targetIP = IPAddress;
		mw = MorphyConcurrent.windowManager.getMessageWindow(targetIP);
	}


	@Override
	public void run() {
		while(true) {
			if (receiving) {
				String response= in.nextLine();
				messageAdd("----------Response---------------");
				while (!response.equals("MorphyResponseEnd")) {
					messageAdd(response);
					response= in.nextLine();
				}
				messageAdd("-------------End-----------------");
				in.close();
				receiving = false; 
			}
			try {
				sleep(100);
			} catch (InterruptedException e) {
				messageAdd("Morphy Cloud >> ERROR 201: Failed to pause the display thread for " + targetIP + " Reason: " + e.getMessage());
			}
		}
	}
	
	public void receive(Socket skt) {
		//open inputStream of the socket
		InputStream inStream;
		try {
			inStream = skt.getInputStream();
		} catch (IOException e) {
			messageAdd("Morphy Cloud >> ERROR 202: Failed to open input stream to " + targetIP + " Reason: " + e.getMessage());
			return;
		};
		in = new Scanner(inStream);
		receiving = true; 
	}
	
	public void messageAdd(String msg) {
		try {
			if (!mw.frame.isVisible()) {
				mw.frame.setVisible(true);
			}
			mw.textArea.append(msg +"\n");
			mw.textArea.repaint();
		}catch(Exception e) {
			mw = new MessageWindow("Message From "+ targetIP);
			MorphyConcurrent.windowManager.updateMessageWindow(targetIP, mw);
			mw.textArea.append(msg +"\n");
			mw.textArea.repaint();
		}
	}
}
