package morphy.runner;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;

public class SaveInfoFile {
	public String fileName ="";
	public String baseDirectory;
	public File infoFile; 
	public FileWriter fileWriter;
	public PrintWriter printWriter;  

	public SaveInfoFile(String fName) {
		fileName = fName; 
		baseDirectory = System.getProperty("user.dir");
		infoFile = new File(baseDirectory + File.separator + fileName);
		try {
			fileWriter = new FileWriter(infoFile, true);
			printWriter = new PrintWriter(fileWriter);
		} catch (IOException e) {
			System.out.println("-- Failed to create file " + fName);
			System.out.println("\tReason: "+ e.getCause());
			return;
		};
	}
	
	public SaveInfoFile(String fPath, String fName) {
		fileName = fName;
		baseDirectory = fPath;
		infoFile = new File(baseDirectory + File.separator + fName);
		try {
			fileWriter = new FileWriter(infoFile, true);
			printWriter = new PrintWriter(fileWriter);
		} catch (IOException e) {
			System.out.println("-- Failed to create file " + fPath + File.separator + fName);
			System.out.println("\tReason: "+ e.getCause());
			return;
		};
	}
	
	public void saveData(String data) {
		printWriter.println(data);
		printWriter.flush();
	}
	
	public void closeInfoFile() {
		printWriter.close();
		try {
			fileWriter.close();
		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			System.out.println("-- Failed to close file " + fileName);
		};
	}
}
