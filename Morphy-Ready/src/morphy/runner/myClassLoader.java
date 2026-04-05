package morphy.runner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;

public class myClassLoader extends ClassLoader {
	 public myClassLoader(ClassLoader parent) {
	        super(parent);
	 }

	 public Class myLoadClass(String fileName) throws ClassNotFoundException {
	     // First try: load by class name via parent classloader.
	     try {
	         return Class.forName(fileName, true, getParent());
	     } catch (ClassNotFoundException e) {
	         // Fallback to URL-based loading below.
	     }
	     try {
	         URL fileUrl = new URL(fileName);
	         URLConnection connection = fileUrl.openConnection();
	         InputStream input = connection.getInputStream();
	         ByteArrayOutputStream buffer = new ByteArrayOutputStream();
	         int data = input.read();

	         while(data != -1){
	            buffer.write(data);
	            data = input.read();
	         }

	         input.close();

	         byte[] classData = buffer.toByteArray();

	         Class result = defineClass(classData, 0, classData.length);
	         return result;
	    } catch (MalformedURLException e) {
	    		System.out.println(" -- error: file not found: " + fileName);
//	            e.printStackTrace();
	    } catch (IOException e) {
    			System.out.println(" -- error: file not found: " + fileName);
//	            e.printStackTrace();
	    }

	    return null;
	}

}
