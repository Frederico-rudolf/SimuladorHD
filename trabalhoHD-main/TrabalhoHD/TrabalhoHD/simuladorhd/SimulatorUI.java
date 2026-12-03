package simuladorhd;

import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Interface Swing sem dependências externas, executada na thread de eventos. */
public final class SimulatorUI extends JPanel {
    private final FileSystem sistema;
    private boolean atualizando;
    private boolean operacaoEmAndamento;
    private final DefaultTableModel modelo = new DefaultTableModel(
            new String[]{"Nome", "Tamanho", "Primeiro bloco", "Blocos"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
        @Override public Class<?> getColumnClass(int column) { return column == 0 ? String.class : column == 1 ? Long.class : Integer.class; }
    };
    private final JTable arquivos = new JTable(modelo);
    private final DefaultTableModel modeloFAT = new DefaultTableModel(new String[]{"Bloco", "Próximo", "Arquivo"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTextArea conteudo = new JTextArea();
    private final JLabel localizacao = new JLabel("Selecione um arquivo para localizar seus blocos.");
    private final JLabel espaco = new JLabel();
    private final JProgressBar uso = new JProgressBar(0, VirtualDisk.QUANTIDADE_BLOCOS);
    private final JButton[] blocos = new JButton[256];
    private final JSpinner pagina = new JSpinner(new SpinnerNumberModel(1, 1,
            (VirtualDisk.QUANTIDADE_BLOCOS + 255) / 256, 1));
    private final JButton exportar = new JButton("Exportar");
    private final JButton editar = new JButton("Editar");
    private final JButton excluir = new JButton("Excluir");
    private final Color livre = new Color(225, 233, 239);
    private final Color ocupado = new Color(74, 126, 167);
    private final Color selecionado = new Color(230, 171, 58);

    public SimulatorUI(FileSystem sistema) throws IOException {
        super(new BorderLayout(12, 12));
        this.sistema = sistema;
        uso.setMaximum(sistema.getQuantidadeBlocos());
        pagina.setModel(new SpinnerNumberModel(1, 1, (sistema.getQuantidadeBlocos() + 255) / 256, 1));
        pagina.setName("pagina");
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JPanel topo = new JPanel(new BorderLayout(8, 8));
        JLabel titulo = new JLabel("Simulador de HD");
        titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, 24f));
        topo.add(titulo, BorderLayout.NORTH);
        JLabel caminho = new JLabel("Imagem: " + sistema.getCaminhoDisco());
        caminho.setToolTipText(caminho.getText());
        topo.add(caminho, BorderLayout.CENTER);
        JPanel comandos = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JButton criar = new JButton("Novo arquivo");
        JButton atualizar = new JButton("Atualizar visualização");
        JButton importar = new JButton("Importar arquivo");
        comandos.add(criar); comandos.add(importar); comandos.add(editar); comandos.add(exportar); comandos.add(excluir); comandos.add(atualizar);
        JPanel gerenciamento = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        JButton redimensionar = new JButton("Redimensionar HD"); redimensionar.setName("redimensionar");
        JButton desfragmentar = new JButton("Desfragmentar HD"); desfragmentar.setName("desfragmentar");
        gerenciamento.add(redimensionar); gerenciamento.add(desfragmentar);
        JPanel ferramentas = new JPanel(new BorderLayout());
        ferramentas.add(comandos, BorderLayout.NORTH); ferramentas.add(gerenciamento, BorderLayout.SOUTH);
        topo.add(ferramentas, BorderLayout.SOUTH);
        redimensionar.addActionListener(e -> redimensionar());
        desfragmentar.addActionListener(e -> desfragmentar());
        add(topo, BorderLayout.NORTH);

        arquivos.setName("arquivos");
        arquivos.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        arquivos.setAutoCreateRowSorter(true);
        arquivos.setRowHeight(27);
        arquivos.getColumnModel().getColumn(1).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            @Override protected void setValue(Object value) {
                long bytes = ((Number) value).longValue();
                super.setValue(StorageSize.formatar(bytes)); setToolTipText(bytes + " bytes");
            }
        });
        arquivos.getSelectionModel().addListSelectionListener(e -> { if (!atualizando && !e.getValueIsAdjusting()) selecionar(); });
        JScrollPane lista = new JScrollPane(arquivos);
        lista.setBorder(BorderFactory.createTitledBorder("Diretório de arquivos"));
        conteudo.setName("conteudo");
        conteudo.setEditable(false);
        conteudo.setLineWrap(true); conteudo.setWrapStyleWord(true);
        conteudo.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        JPanel leitura = new JPanel(new BorderLayout(8, 8));
        leitura.add(new JScrollPane(conteudo), BorderLayout.CENTER);
        leitura.add(localizacao, BorderLayout.SOUTH);
        JTabbedPane abas = new JTabbedPane();
        abas.addTab("Conteúdo e localização", leitura);
        JPanel mapa = new JPanel(new BorderLayout(8, 8));
        JPanel grade = new JPanel(new GridLayout(16, 16, 3, 3));
        for (int i = 0; i < blocos.length; i++) {
            final int indice = i;
            JButton b = new JButton(String.valueOf(i));
            b.setMargin(new Insets(2, 2, 2, 2));
            b.setOpaque(true); b.setBorderPainted(false);
            b.addActionListener(e -> mostrarBloco(((Integer) pagina.getValue() - 1) * 256 + indice));
            blocos[i] = b; grade.add(b);
        }
        JPanel navegacao = new JPanel(new FlowLayout(FlowLayout.LEFT));
        navegacao.add(new JLabel("Página de blocos:")); navegacao.add(pagina);
        navegacao.add(new JLabel("Cinza: livre • Azul: ocupado • Amarelo: selecionado"));
        mapa.add(navegacao, BorderLayout.NORTH);
        pagina.addChangeListener(e -> { if (!atualizando) selecionar(); });
        mapa.add(new JScrollPane(grade), BorderLayout.CENTER);
        abas.addTab("Mapa dos blocos", mapa);
        JTable tabelaFAT = new JTable(modeloFAT);
        tabelaFAT.setName("fat");
        JPanel painelFAT = new JPanel(new BorderLayout(8, 8));
        painelFAT.add(new JLabel("256 blocos por página. Altere a página na aba Mapa dos blocos."), BorderLayout.NORTH);
        painelFAT.add(new JScrollPane(tabelaFAT), BorderLayout.CENTER);
        abas.addTab("Tabela FAT", painelFAT);
        JSplitPane divisao = new JSplitPane(JSplitPane.VERTICAL_SPLIT, lista, abas);
        divisao.setResizeWeight(0.35);
        divisao.setPreferredSize(new Dimension(980, 570));
        add(divisao, BorderLayout.CENTER);
        JPanel rodape = new JPanel(new BorderLayout(8, 8));
        uso.setStringPainted(true);
        rodape.add(espaco, BorderLayout.NORTH); rodape.add(uso, BorderLayout.SOUTH);
        add(rodape, BorderLayout.SOUTH);
        importar.addActionListener(e -> importar());
        exportar.addActionListener(e -> exportar());
        criar.addActionListener(e -> abrirEditor(false));
        editar.addActionListener(e -> abrirEditor(true));
        excluir.addActionListener(e -> excluirSelecionado());
        atualizar.addActionListener(e -> { try { atualizar(); } catch (IOException ex) { erro(ex); } });
        atualizar();
    }

    private String nomeSelecionado() {
        int linha = arquivos.getSelectedRow();
        return linha < 0 ? null : (String) modelo.getValueAt(arquivos.convertRowIndexToModel(linha), 0);
    }

    public void atualizar() throws IOException {
        String nome = nomeSelecionado();
        atualizando = true;
        try {
            int maxPagina = (sistema.getQuantidadeBlocos() + 255) / 256;
            int paginaAtual = Math.min((Integer) pagina.getValue(), maxPagina);
            pagina.setModel(new SpinnerNumberModel(paginaAtual, 1, maxPagina, 1));
            uso.setMaximum(sistema.getQuantidadeBlocos());
            modelo.setRowCount(0);
            for (FileEntry f : sistema.getArquivos()) {
                int n = (int) Math.max(1, (f.getTamanho() + sistema.getTamanhoBloco() - 1) / sistema.getTamanhoBloco());
                modelo.addRow(new Object[]{f.getNome(), f.getTamanho(), f.getBlocoInicial(), n});
            }
            int livres = sistema.getBlocosLivres();
            long livre = (long) livres * sistema.getTamanhoBloco();
            espaco.setText("Capacidade: " + StorageSize.formatar(sistema.getCapacidade())
                    + " | Usado: " + StorageSize.formatar(sistema.getCapacidade() - livre)
                    + " | Livre: " + StorageSize.formatar(livre)
                    + " | Bloco: " + StorageSize.formatar(sistema.getTamanhoBloco()));
            espaco.setToolTipText("Capacidade: " + sistema.getCapacidade() + " bytes | Livre: " + livre + " bytes");
            uso.setValue(sistema.getQuantidadeBlocos() - livres);
            uso.setString((sistema.getQuantidadeBlocos() - livres) + " / " + sistema.getQuantidadeBlocos() + " blocos ocupados");
            if (nome != null) selecionarNome(nome);
        } finally { atualizando = false; }
        selecionar();
    }

    private void selecionarNome(String nome) {
        for (int i = 0; i < modelo.getRowCount(); i++) {
            if (modelo.getValueAt(i, 0).equals(nome)) {
                int linha = arquivos.convertRowIndexToView(i);
                arquivos.setRowSelectionInterval(linha, linha);
                return;
            }
        }
    }

    private void selecionar() {
        String nome = nomeSelecionado();
        editar.setEnabled(false); excluir.setEnabled(nome != null); exportar.setEnabled(nome != null);
        int inicio = ((Integer) pagina.getValue() - 1) * 256;
        int[] fat = sistema.getPaginaFAT(inicio, 256);
        String[] donos = sistema.getDonosPagina(inicio, 256);
        modeloFAT.setRowCount(0);
        for (int i = 0; i < blocos.length; i++) {
            int bloco = inicio + i;
            blocos[i].setText(String.valueOf(bloco)); blocos[i].setEnabled(i < fat.length);
            if (i >= fat.length) continue;
            boolean pertence = nome != null && nome.equals(donos[i]);
            blocos[i].setBackground(pertence ? selecionado : fat[i] == FAT.LIVRE ? livre : ocupado);
            blocos[i].setForeground(pertence || fat[i] == FAT.LIVRE ? Color.BLACK : Color.WHITE);
            String proximo = fat[i] == FAT.LIVRE ? "LIVRE" : fat[i] == FAT.FIM ? "FIM" : String.valueOf(fat[i]);
            blocos[i].setToolTipText("Bloco " + bloco + " | " + proximo + " | byte "
                    + (sistema.getInicioDados() + (long) bloco * sistema.getTamanhoBloco()));
            modeloFAT.addRow(new Object[]{bloco, proximo, donos[i] == null ? "—" : donos[i]});
        }
        if (nome == null) {
            conteudo.setText(""); localizacao.setText("Selecione um arquivo para localizar seus blocos.");
            return;
        }
        try {
            FileEntry arquivo = sistema.getArquivo(nome);
            byte[] dados = sistema.lerPrevia(nome);
            String textoArquivo = textoPrevia(dados, arquivo.getTamanho() > dados.length);
            editar.setEnabled(textoArquivo != null && arquivo.getTamanho() <= FileSystem.LIMITE_LEITURA);
            boolean parcial = arquivo.getTamanho() > dados.length;
            conteudo.setText(textoArquivo == null ? "Arquivo binário. Use Exportar para abrir no programa apropriado."
                    : textoArquivo + (parcial ? "\n\n[Prévia limitada aos primeiros 64 KiB. Exporte para ler o documento completo.]" : ""));
            conteudo.setCaretPosition(0);
            int[] cadeia = sistema.getBlocosArquivo(nome, 32);
            long total = Math.max(1, (arquivo.getTamanho() + sistema.getTamanhoBloco() - 1) / sistema.getTamanhoBloco());
            String texto = Arrays.toString(cadeia) + (total > cadeia.length ? " … (" + total + " blocos)" : " → FIM");
            localizacao.setText("Cadeia FAT: " + (texto.length() > 100 ? texto.substring(0, 100) + "…" : texto));
            localizacao.setToolTipText(texto);
        } catch (IOException e) { erro(e); }
    }

    private void mostrarBloco(int indice) {
        String dono = sistema.getDonosPagina(indice, 1)[0];
        if (dono != null) selecionarNome(dono);
        else JOptionPane.showMessageDialog(this, "O bloco " + indice + " está livre.");
    }

    static String textoPrevia(byte[] dados, boolean parcial) {
        if (!parcial) return textoEditavel(dados);
        java.nio.charset.CharsetDecoder decoder = java.nio.charset.StandardCharsets.UTF_8.newDecoder();
        java.nio.CharBuffer caracteres = java.nio.CharBuffer.allocate(dados.length);
        java.nio.charset.CoderResult resultado = decoder.decode(java.nio.ByteBuffer.wrap(dados), caracteres, false);
        if (resultado.isError()) return null;
        caracteres.flip();
        String texto = caracteres.toString();
        return texto.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') ? null : texto;
    }

    static String textoEditavel(byte[] dados) {
        if (dados.length > 1024 * 1024) return null;
        try {
            String texto = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(dados)).toString();
            if (texto.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) return null;
            return texto;
        } catch (java.nio.charset.CharacterCodingException e) { return null; }
    }

    private void importar() {
        JFileChooser seletor = new JFileChooser();
        seletor.setDialogTitle("Importar arquivo para o HD simulado");
        if (seletor.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        java.nio.file.Path origem = seletor.getSelectedFile().toPath();
        executar("Importando arquivo…", () -> sistema.importarArquivo(origem),
                () -> selecionarNome(origem.getFileName().toString()));
    }

    private void exportar() {
        String nome = nomeSelecionado();
        if (nome == null) return;
        JFileChooser seletor = new JFileChooser();
        seletor.setDialogTitle("Exportar arquivo do HD simulado (escolha um destino novo)");
        seletor.setSelectedFile(new java.io.File(nome));
        if (seletor.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        java.nio.file.Path destino = seletor.getSelectedFile().toPath();
        executar("Exportando arquivo…", () -> sistema.exportarArquivo(nome, destino),
                () -> JOptionPane.showMessageDialog(this, "Arquivo exportado com sucesso."));
    }

    private void abrirEditor(boolean alteracao) {
        String selecionado = nomeSelecionado();
        if (alteracao && selecionado == null) return;
        JTextField nome = new JTextField(alteracao ? selecionado : "", 30);
        nome.setEditable(!alteracao);
        JTextArea texto = new JTextArea(15, 55);
        texto.setLineWrap(true); texto.setWrapStyleWord(true);
        try {
            if (alteracao) {
                String atual = textoEditavel(sistema.lerBytes(selecionado));
                if (atual == null) return;
                texto.setText(atual);
            }
        }
        catch (IOException e) { erro(e); return; }
        JPanel formulario = new JPanel(new BorderLayout(8, 8));
        JPanel cabecalho = new JPanel(new BorderLayout(8, 8));
        cabecalho.add(new JLabel("Nome:"), BorderLayout.WEST); cabecalho.add(nome, BorderLayout.CENTER);
        formulario.add(cabecalho, BorderLayout.NORTH);
        formulario.add(new JScrollPane(texto), BorderLayout.CENTER);
        formulario.add(new JLabel("Conteúdo em UTF-8 • Arquivos vazios ocupam um bloco."), BorderLayout.SOUTH);
        while (JOptionPane.showConfirmDialog(this, formulario, alteracao ? "Editar arquivo" : "Novo arquivo",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            String nomeNovo = nome.getText(), conteudoNovo = texto.getText();
            executar("Salvando arquivo…", () -> {
                if (alteracao) sistema.alterarArquivo(selecionado, conteudoNovo);
                else sistema.criarArquivo(nomeNovo, conteudoNovo);
            }, () -> selecionarNome(nomeNovo));
            return;
        }
    }

    private void excluirSelecionado() {
        String nome = nomeSelecionado();
        if (nome == null) return;
        if (JOptionPane.showConfirmDialog(this, "Excluir o arquivo “" + nome + "”?", "Confirmar exclusão",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) {
            executar("Excluindo arquivo…", () -> sistema.excluirArquivo(nome), () -> {});
        }
    }

    private void redimensionar() {
        StorageSize.Unit inicial = StorageSize.unidade(sistema.getCapacidade());
        JTextField tamanho = new JTextField(StorageSize.valor(sistema.getCapacidade(), inicial), 16);
        tamanho.setName("novaCapacidade");
        JComboBox<StorageSize.Unit> unidade = new JComboBox<>(StorageSize.Unit.values());
        unidade.setName("unidadeCapacidade"); unidade.setSelectedItem(inicial);
        JPanel formulario = new JPanel(new GridLayout(0, 1, 4, 8));
        formulario.add(new JLabel("Nova capacidade (4 KB a 10 GB, em múltiplos de 4 KB):"));
        JPanel valor = new JPanel(new BorderLayout(8, 0)); valor.add(tamanho, BorderLayout.CENTER); valor.add(unidade, BorderLayout.EAST);
        formulario.add(valor);
        formulario.add(new JLabel("1 MB = 1.024 KB • 1 GB = 1.024 MB • Decimais: 1,5 ou 1.5"));
        formulario.add(new JLabel("Mínimo atual: " + StorageSize.formatarExato(sistema.getCapacidadeMinimaAtual())));
        formulario.add(new JLabel("Mínimo após desfragmentar: " + StorageSize.formatarExato(sistema.getCapacidadeMinimaCompactada())));
        formulario.add(new JLabel("Se houver blocos além do novo limite, use Desfragmentar HD primeiro."));
        while (JOptionPane.showConfirmDialog(this, formulario, "Redimensionar HD",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                long bytes = StorageSize.converter(tamanho.getText(), (StorageSize.Unit) unidade.getSelectedItem());
                if (bytes < sistema.getCapacidadeMinimaAtual()) {
                    throw new IOException(bytes < sistema.getCapacidadeMinimaCompactada()
                            ? "Os documentos não cabem nessa capacidade."
                            : "Desfragmente o HD antes de reduzir para esse tamanho.");
                }
                executar("Redimensionando HD…", () -> sistema.redimensionar(bytes),
                        () -> JOptionPane.showMessageDialog(this, "HD redimensionado para " + StorageSize.formatar(sistema.getCapacidade()) + "."));
                return;
            } catch (IOException e) { erro(e); }
        }
    }

    private void desfragmentar() {
        if (JOptionPane.showConfirmDialog(this,
                "Reorganizar os arquivos em blocos consecutivos no início do HD?\n"
                + "A capacidade será mantida. Depois você poderá reduzi-la em Redimensionar HD.",
                "Desfragmentar HD", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
        executar("Desfragmentando HD…", () -> sistema.desfragmentar(),
                () -> JOptionPane.showMessageDialog(this, "Desfragmentação concluída.\nMínimo para redução: "
                        + StorageSize.formatarExato(sistema.getCapacidadeMinimaAtual()) + "."));
    }

    public boolean isOperacaoEmAndamento() { return operacaoEmAndamento; }

    private interface Trabalho { void executar() throws IOException; }
    private void habilitar(Container container, boolean ativo) {
        for (Component c : container.getComponents()) {
            c.setEnabled(ativo);
            if (c instanceof Container) habilitar((Container) c, ativo);
        }
    }
    private void executar(String mensagem, Trabalho trabalho, Runnable concluido) {
        operacaoEmAndamento = true;
        habilitar(this, false); uso.setIndeterminate(true); uso.setString(mensagem);
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception { trabalho.executar(); return null; }
            @Override protected void done() {
                operacaoEmAndamento = false;
                habilitar(SimulatorUI.this, true); uso.setIndeterminate(false);
                boolean sucesso = false;
                try { get(); sucesso = true; }
                catch (Exception e) {
                    Throwable causa = e.getCause() == null ? e : e.getCause();
                    erro(new IOException(causa.getMessage(), causa));
                }
                try { atualizar(); if (sucesso) concluido.run(); } catch (IOException e) { erro(e); }
            }
        }.execute();
    }

    private void erro(Exception e) {
        JOptionPane.showMessageDialog(this, e.getMessage(), "Operação não concluída", JOptionPane.ERROR_MESSAGE);
    }
}
