package Command;

import java.awt.*;

import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

public class MessageWindow extends JFrame {
	public JFrame frame = new JFrame();
	public JTextArea textArea;
	public JScrollPane areaScrollPane;
	
	public MessageWindow(String title) {
		textArea = new JTextArea();
		textArea.setFont(new Font("Serif", Font.PLAIN, 14));
		textArea.setLineWrap(true);
		textArea.setWrapStyleWord(true);
		textArea.setEditable(false);
		areaScrollPane = new JScrollPane(textArea);
		setLayout(new BorderLayout(5,5));
		areaScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
		areaScrollPane.setPreferredSize(new Dimension(600, 400));

		frame.setTitle(title);
		frame.add(areaScrollPane);
		frame.pack();
		frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
		frame.setResizable(true);
		frame.setVisible(true);
	}
}
