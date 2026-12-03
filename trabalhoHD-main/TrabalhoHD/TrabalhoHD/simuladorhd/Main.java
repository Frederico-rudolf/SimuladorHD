package simuladorhd;

import java.awt.GraphicsEnvironment;
import java.nio.file.*;
import javax.swing.*;

public final class Main {
    private Main() { }

    public static void main(String[] args) {
        boolean console = false;
        String pasta = null;
        long capacidade = VirtualDisk.CAPACIDADE_PADRAO;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--console")) console = true;
            else if (args[i].equals("--hd") && i + 1 < args.length) pasta = args[++i];
            else if (args[i].equals("--capacity-mib") && i + 1 < args.length) {
                try { capacidade = Math.multiplyExact(Long.parseLong(args[++i]), 1024L * 1024); }
                catch (NumberFormatException | ArithmeticException e) { System.err.println("Capacidade inválida."); return; }
            }
            else {
                System.err.println("Uso: simuladorhd.Main [--console] [--hd pasta] [--capacity-mib 1..10240]");
                return;
            }
        }
        if (pasta == null) {
            Path projeto = Path.of("TrabalhoHD", "TrabalhoHD");
            pasta = Files.isDirectory(projeto.resolve("simuladorhd"))
                    ? projeto.resolve("HD_VIRTUAL").toString() : "HD_VIRTUAL";
        }
        if (console) { ConsoleMain.executar(pasta, capacidade); return; }
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("A interface precisa de um ambiente gráfico. Use --console no terminal sem display.");
            return;
        }
        final String diretorio = pasta;
        final long capacidadeNova = capacidade;
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                FileSystem sistema = new FileSystem(diretorio, capacidadeNova);
                try {
                    SimulatorUI painel = new SimulatorUI(sistema);
                    JFrame janela = new JFrame("Simulador de HD • FAT");
                    janela.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
                    janela.setContentPane(painel);
                    janela.addWindowListener(new java.awt.event.WindowAdapter() {
                        @Override public void windowClosing(java.awt.event.WindowEvent e) {
                            if (painel.isOperacaoEmAndamento()) {
                                JOptionPane.showMessageDialog(janela, "Aguarde a operação do HD terminar antes de fechar.");
                            } else janela.dispose();
                        }
                        @Override public void windowClosed(java.awt.event.WindowEvent e) {
                            try { sistema.close(); } catch (java.io.IOException ex) { ex.printStackTrace(); }
                        }
                    });
                    janela.pack();
                    janela.setMinimumSize(new java.awt.Dimension(900, 650));
                    janela.setLocationRelativeTo(null);
                    janela.setVisible(true);
                } catch (Exception e) {
                    sistema.close();
                    throw e;
                }
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, e.getMessage(), "Não foi possível abrir o HD", JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
