package Command;

import java.util.ArrayList;
import java.util.List;

public class WindowManager {
	private List<String> IPs = new ArrayList<String>();
	private List<MessageWindow> MWs = new ArrayList<MessageWindow>();
	
	public MessageWindow getMessageWindow(String IPAddress) {
		for (int i=0; i<IPs.size(); i++) {
			if (IPs.get(i).equals(IPAddress)) {
				return MWs.get(i);
			}
		}
		IPs.add(IPAddress);
		MessageWindow mw = new MessageWindow("Messages from " + IPAddress);
		MWs.add(mw);
		return (mw);
	}
	
	public void updateMessageWindow(String IPAddress, MessageWindow mw) {
		for (int i=0; i<IPs.size(); i++) {
			if (IPs.get(i).equals(IPAddress)) {
				MWs.add(i, mw);
				return;
			}
		}
		IPs.add(IPAddress);
		MWs.add(mw);
		return;
	}
	
	public void closeAllWindows() {
		for (int i=0; i<IPs.size(); i++) {
				MWs.get(i).frame.dispose();;
		}
	}
}
