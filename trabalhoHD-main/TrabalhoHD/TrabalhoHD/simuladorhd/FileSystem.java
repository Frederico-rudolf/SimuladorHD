package simuladorhd;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class FileSystem implements AutoCloseable {
    public static final int LIMITE_LEITURA = 1024 * 1024;
    public static final int LIMITE_PREVIA = 64 * 1024;
    private final VirtualDisk disco;
    public FileSystem(String pasta) throws IOException { disco = new VirtualDisk(pasta); }
    public FileSystem(String pasta, long capacidade) throws IOException { disco = new VirtualDisk(pasta, capacidade); }

    private FileEntry buscar(String nome) throws IOException {
        return disco.estadoAtual().arquivos.stream().filter(f -> f.getNome().equalsIgnoreCase(nome)).findFirst()
                .orElseThrow(() -> new IOException("Arquivo não encontrado."));
    }
    public synchronized FileEntry getArquivo(String nome) throws IOException {
        FileEntry f = buscar(nome); return new FileEntry(f.getNome(), f.getTamanho(), f.getBlocoInicial());
    }

    public synchronized void criarArquivo(String nome, String conteudo) throws IOException {
        byte[] dados = texto(conteudo);
        gravar(nome, new ByteArrayInputStream(dados), dados.length, false);
    }
    public synchronized void alterarArquivo(String nome, String conteudo) throws IOException {
        byte[] dados = texto(conteudo);
        gravar(buscar(nome).getNome(), new ByteArrayInputStream(dados), dados.length, true);
    }
    private byte[] texto(String conteudo) throws IOException {
        if (conteudo.length() > LIMITE_LEITURA) throw new IOException("Editor limitado a 1 MiB; importe arquivos maiores.");
        byte[] dados = conteudo.getBytes(StandardCharsets.UTF_8);
        if (dados.length > LIMITE_LEITURA) throw new IOException("Editor limitado a 1 MiB; importe arquivos maiores.");
        return dados;
    }

    private void gravar(String nome, InputStream origem, long tamanho, boolean substituir) throws IOException {
        VirtualDisk.validarNome(nome);
        if (tamanho < 0 || tamanho > disco.getCapacidade()) throw new IOException("Espaço insuficiente no HD.");
        VirtualDisk.State s = disco.copiarEstado();
        FileEntry anterior = null;
        for (FileEntry f : s.arquivos) if (f.getNome().equalsIgnoreCase(nome)) anterior = f;
        if (anterior != null && !substituir) throw new IOException("Já existe um arquivo com esse nome.");
        int necessarios = (int) Math.max(1, (tamanho + disco.getTamanhoBloco() - 1) / disco.getTamanhoBloco());
        int livres = getBlocosLivres();
        if (necessarios > livres) throw new IOException(substituir
                ? "Espaço livre insuficiente para editar com segurança; o original foi preservado."
                : "Espaço insuficiente no HD.");
        int primeiro = -1, ultimo = -1, alocados = 0;
        byte[] buffer = new byte[disco.getTamanhoBloco()]; long restante = tamanho;
        for (int bloco = 0; bloco < s.fat.length && alocados < necessarios; bloco++) {
            if (s.fat[bloco] != FAT.LIVRE) continue;
            int n = (int) Math.min(buffer.length, restante), lidos = 0;
            while (lidos < n) {
                int leitura = origem.read(buffer, lidos, n - lidos);
                if (leitura < 0) throw new IOException("Arquivo de origem foi truncado durante a importação.");
                if (leitura == 0) continue;
                lidos += leitura;
            }
            disco.escreverBloco(bloco, buffer, n);
            if (primeiro < 0) primeiro = bloco;
            if (ultimo >= 0) s.fat[ultimo] = bloco;
            s.fat[bloco] = FAT.FIM; ultimo = bloco; alocados++; restante -= n;
        }
        if (origem.read() != -1) throw new IOException("Arquivo de origem cresceu durante a importação.");
        // Só libera o original depois de gravar a nova cadeia em blocos livres.
        if (anterior != null) remover(s, anterior);
        s.arquivos.add(new FileEntry(nome, tamanho, primeiro));
        disco.salvar(s);
    }

    public String lerArquivo(String nome) throws IOException { return new String(lerBytes(nome), StandardCharsets.UTF_8); }
    public synchronized byte[] lerBytes(String nome) throws IOException {
        FileEntry f = buscar(nome);
        if (f.getTamanho() > LIMITE_LEITURA) throw new IOException("Leitura em memória limitada a 1 MiB; use exportar ou copiarPara.");
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) f.getTamanho());
        copiar(f, out, f.getTamanho()); return out.toByteArray();
    }
    public synchronized byte[] lerPrevia(String nome) throws IOException {
        FileEntry f = buscar(nome); int tamanho = (int) Math.min(LIMITE_PREVIA, f.getTamanho());
        ByteArrayOutputStream out = new ByteArrayOutputStream(tamanho); copiar(f, out, tamanho); return out.toByteArray();
    }
    public synchronized void copiarPara(String nome, OutputStream destino) throws IOException {
        FileEntry f = buscar(nome); copiar(f, destino, f.getTamanho());
    }
    private void copiar(FileEntry f, OutputStream destino, long limite) throws IOException {
        byte[] buffer = new byte[disco.getTamanhoBloco()];
        long restante = Math.min(limite, f.getTamanho()); int atual = f.getBlocoInicial();
        int[] fat = disco.estadoAtual().fat;
        while (restante > 0) {
            int n = (int) Math.min(buffer.length, restante);
            disco.lerBloco(atual, buffer, n); destino.write(buffer, 0, n); restante -= n; atual = fat[atual];
        }
    }
    private void remover(VirtualDisk.State s, FileEntry f) {
        int atual = f.getBlocoInicial();
        while (atual != FAT.FIM) { int proximo = s.fat[atual]; s.fat[atual] = FAT.LIVRE; atual = proximo; }
        s.arquivos.remove(f);
    }
    public synchronized void excluirArquivo(String nome) throws IOException {
        VirtualDisk.State s = disco.copiarEstado();
        FileEntry f = s.arquivos.stream().filter(a -> a.getNome().equalsIgnoreCase(nome)).findFirst()
                .orElseThrow(() -> new IOException("Arquivo não encontrado."));
        remover(s, f); disco.salvar(s);
    }
    /** Importa por fluxo; o chamador continua responsável por fechar a origem. */
    public synchronized void importarArquivo(String nome, InputStream origem, long tamanho) throws IOException {
        gravar(nome, origem, tamanho, false);
    }
    public synchronized void importarArquivo(Path origem) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(origem), 65536)) {
            gravar(origem.getFileName().toString(), in, Files.size(origem), false);
        }
    }
    public synchronized void exportarArquivo(String nome, Path destino) throws IOException {
        buscar(nome);
        // Não remove um destino preexistente, inclusive quando a abertura falha.
        OutputStream stream = Files.newOutputStream(destino, StandardOpenOption.CREATE_NEW);
        try (OutputStream out = new BufferedOutputStream(stream, 65536)) { copiarPara(nome, out); }
        catch (IOException e) { try { Files.deleteIfExists(destino); } catch (IOException ex) { e.addSuppressed(ex); } throw e; }
    }
    public synchronized List<FileEntry> getArquivos() {
        List<FileEntry> lista = new ArrayList<>();
        for (FileEntry f : disco.estadoAtual().arquivos) lista.add(new FileEntry(f.getNome(), f.getTamanho(), f.getBlocoInicial()));
        return lista;
    }
    public synchronized int[] getTabelaFAT() { return disco.estadoAtual().fat.clone(); }
    public synchronized int[] getPaginaFAT(int inicio, int limite) {
        return Arrays.copyOfRange(disco.estadoAtual().fat, inicio, Math.min(inicio + limite, disco.getQuantidadeBlocos()));
    }
    public synchronized String[] getDonosPagina(int inicio, int limite) {
        String[] donos = new String[Math.min(limite, disco.getQuantidadeBlocos() - inicio)];
        int[] fat = disco.estadoAtual().fat;
        for (FileEntry f : disco.estadoAtual().arquivos) {
            for (int atual = f.getBlocoInicial(); atual != FAT.FIM; atual = fat[atual]) {
                if (atual >= inicio && atual < inicio + donos.length) donos[atual - inicio] = f.getNome();
            }
        }
        return donos;
    }
    public synchronized int[] getBlocosArquivo(String nome) throws IOException { return getBlocosArquivo(nome, disco.getQuantidadeBlocos()); }
    public synchronized int[] getBlocosArquivo(String nome, int limite) throws IOException {
        FileEntry f = buscar(nome);
        int n = (int) Math.min(limite, Math.max(1, (f.getTamanho() + disco.getTamanhoBloco() - 1) / disco.getTamanhoBloco()));
        int[] blocos = new int[n]; int atual = f.getBlocoInicial();
        for (int i = 0; i < n; i++) { blocos[i] = atual; atual = disco.estadoAtual().fat[atual]; }
        return blocos;
    }
    public synchronized int getBlocosLivres() {
        int livres = 0; for (int valor : disco.estadoAtual().fat) if (valor == FAT.LIVRE) livres++; return livres;
    }
    public synchronized void redimensionar(long capacidade) throws IOException { disco.redimensionar(capacidade); }
    public synchronized void desfragmentar() throws IOException { disco.desfragmentar(); }
    /** Limite atual de redução; após desfragmentar, equivale ao total de blocos ocupados. */
    public synchronized long getCapacidadeMinimaAtual() {
        int[] fat = disco.estadoAtual().fat;
        for (int i = fat.length - 1; i >= 0; i--) if (fat[i] != FAT.LIVRE) return (long) (i + 1) * disco.getTamanhoBloco();
        return disco.getTamanhoBloco();
    }
    public synchronized long getCapacidadeMinimaCompactada() {
        return Math.max(1L, disco.getQuantidadeBlocos() - getBlocosLivres()) * disco.getTamanhoBloco();
    }
    public int getQuantidadeBlocos() { return disco.getQuantidadeBlocos(); }
    public int getTamanhoBloco() { return disco.getTamanhoBloco(); }
    public long getCapacidade() { return disco.getCapacidade(); }
    public long getInicioDados() { return disco.getInicioDados(); }
    public Path getCaminhoDisco() { return disco.getCaminho(); }
    public void listarArquivos() { getArquivos().forEach(System.out::println); }
    public void mostrarEspaco() { System.out.printf("Capacidade: %s | Usado: %s | Livre: %s%n", StorageSize.formatar(getCapacidade()), StorageSize.formatar(getCapacidade() - (long) getBlocosLivres() * getTamanhoBloco()), StorageSize.formatar((long) getBlocosLivres() * getTamanhoBloco())); }
    public void mostrarFAT() {
        int[] tabela = getTabelaFAT();
        for (int i = 0; i < tabela.length; i++) System.out.printf("%d → %s%n", i, tabela[i] == FAT.LIVRE ? "LIVRE" : tabela[i] == FAT.FIM ? "FIM" : tabela[i]);
    }
    @Override public synchronized void close() throws IOException { disco.close(); }
}
