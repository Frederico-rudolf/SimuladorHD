package simuladorhd;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32;

/** A imagem permanece no disco. Apenas FAT e diretório são mantidos em memória. */
public final class VirtualDisk implements AutoCloseable {
    public static final int TAMANHO_BLOCO = 4096;
    public static final int QUANTIDADE_BLOCOS = 2560;
    public static final long CAPACIDADE_PADRAO = (long) TAMANHO_BLOCO * QUANTIDADE_BLOCOS;
    public static final long CAPACIDADE_MAXIMA = 10L * 1024 * 1024 * 1024;
    static final int MAGIC = 0x48444654;
    static final int CABECALHO = 32;
    static final int DIRETORIO_RESERVADO = 1024 * 1024;
    private final Path imagem;
    private final FileChannel canalTrava;
    private final FileLock trava;
    private RandomAccessFile arquivo;
    private int quantidade;
    private int tamanhoBloco;
    private int slotAtivo;
    private long geracao;
    private State estado;

    static final class State {
        final int[] fat;
        final List<FileEntry> arquivos = new ArrayList<>();
        State(int quantidade) { fat = new int[quantidade]; Arrays.fill(fat, FAT.LIVRE); }
        State copiar() {
            State copia = new State(fat.length);
            System.arraycopy(fat, 0, copia.fat, 0, fat.length);
            for (FileEntry f : arquivos) copia.arquivos.add(new FileEntry(f.getNome(), f.getTamanho(), f.getBlocoInicial()));
            return copia;
        }
    }

    public VirtualDisk(String pasta) throws IOException { this(pasta, CAPACIDADE_PADRAO); }

    public VirtualDisk(String pasta, long capacidade) throws IOException {
        if (capacidade <= 0 || capacidade > CAPACIDADE_MAXIMA || capacidade % TAMANHO_BLOCO != 0) {
            throw new IOException("Capacidade deve ser múltipla de 4096 bytes e no máximo 10 GiB.");
        }
        Path diretorio = Path.of(pasta).toAbsolutePath().normalize();
        Files.createDirectories(diretorio);
        imagem = diretorio.resolve("hd.fat");
        canalTrava = FileChannel.open(diretorio.resolve("hd.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock obtida;
        try { obtida = canalTrava.tryLock(); }
        catch (IOException | OverlappingFileLockException e) {
            canalTrava.close(); throw new IOException("Este HD já está aberto em outro simulador.", e);
        }
        if (obtida == null) { canalTrava.close(); throw new IOException("Este HD já está aberto em outro simulador."); }
        trava = obtida;
        try {
            ImageReplacement.recuperarSeAusente(imagem);
            if (!Files.exists(imagem)) {
                if (Files.exists(diretorio.resolve("disco.fat")) || Files.exists(diretorio.resolve("tabela.fat"))
                        || Files.exists(diretorio.resolve("diretorio.fat"))) migrarLegado(diretorio);
                else criar(capacidade);
            } else {
                try (RandomAccessFile in = new RandomAccessFile(imagem.toFile(), "r")) {
                    if (in.readInt() != MAGIC) throw new IOException("Assinatura inválida.");
                    int versao = in.readInt();
                    if (versao == 1) migrarVersaoUm(in);
                    else if (versao != 2) throw new IOException("Versão de HD incompatível.");
                }
            }
            arquivo = new RandomAccessFile(imagem.toFile(), "rw");
            carregar();
            ImageReplacement.limparBackup(imagem);
        } catch (IOException | RuntimeException e) { close(); throw e; }
    }

    private static long tamanhoSlot(int n) { return 16L + n * 4L + DIRETORIO_RESERVADO; }
    private long tamanhoSlot() { return tamanhoSlot(quantidade); }
    private long posicaoSlot(int slot) { return CABECALHO + slot * tamanhoSlot(); }
    public long getInicioDados() { return CABECALHO + 2 * tamanhoSlot(); }

    private void criar(long capacidade) throws IOException {
        quantidade = (int) (capacidade / TAMANHO_BLOCO); tamanhoBloco = TAMANHO_BLOCO;
        publicarNova(new State(quantidade), null);
    }

    private void publicarNova(State inicial, Copiador copiador) throws IOException {
        Path temporario = Files.createTempFile(imagem.getParent(), "hd-", ".tmp");
        try {
            try (RandomAccessFile out = new RandomAccessFile(temporario.toFile(), "rw")) {
                out.writeInt(MAGIC); out.writeInt(2); out.writeInt(tamanhoBloco); out.writeInt(quantidade);
                out.writeLong(tamanhoSlot()); out.writeLong(getInicioDados());
                // Reserva lógica: sistemas com arquivos esparsos não precisam materializar os zeros.
                out.setLength(getInicioDados() + (long) quantidade * tamanhoBloco);
                if (copiador != null) copiador.copiar(out, getInicioDados());
                escreverSlot(out, 0, 1, inicial);
                out.getFD().sync();
            }
            ImageReplacement.substituir(temporario, imagem);
        } finally { Files.deleteIfExists(temporario); }
    }
    private interface Copiador { void copiar(RandomAccessFile out, long inicioDados) throws IOException; }

    private void carregar() throws IOException {
        arquivo.seek(0);
        if (arquivo.readInt() != MAGIC || arquivo.readInt() != 2) throw new IOException("Cabeçalho inválido.");
        tamanhoBloco = arquivo.readInt(); quantidade = arquivo.readInt();
        if (tamanhoBloco != TAMANHO_BLOCO || quantidade <= 0
                || (long) quantidade * tamanhoBloco > CAPACIDADE_MAXIMA) throw new IOException("Geometria inválida.");
        if (arquivo.readLong() != tamanhoSlot() || arquivo.readLong() != getInicioDados()
                || arquivo.length() != getInicioDados() + (long) quantidade * tamanhoBloco) throw new IOException("Imagem truncada ou tamanho inválido.");
        long a = verificarSlot(0), b = verificarSlot(1);
        if (a < 1 && b < 1) throw new IOException("Nenhuma cópia íntegra dos metadados do HD.");
        slotAtivo = a >= b ? 0 : 1; geracao = Math.max(a, b);
        arquivo.seek(posicaoSlot(slotAtivo) + 16);
        estado = new State(quantidade);
        DataInputStream entrada = entrada(arquivo);
        for (int i = 0; i < quantidade; i++) estado.fat[i] = entrada.readInt();
        estado.arquivos.addAll(Directory.ler(entrada));
        validar(estado, tamanhoBloco);
    }

    private static DataInputStream entrada(RandomAccessFile in) {
        return new DataInputStream(new BufferedInputStream(new InputStream() {
            @Override public int read() throws IOException { return in.read(); }
            @Override public int read(byte[] b, int off, int len) throws IOException { return in.read(b, off, len); }
        }, 65536));
    }

    private long verificarSlot(int slot) throws IOException {
        arquivo.seek(posicaoSlot(slot));
        long geracaoLida = arquivo.readLong(); int tamanho = arquivo.readInt(); int checksum = arquivo.readInt();
        if (geracaoLida < 1 || tamanho < quantidade * 4L + 4 || tamanho > tamanhoSlot() - 16) return -1;
        CRC32 crc = new CRC32(); byte[] buffer = new byte[65536];
        int restante = tamanho;
        while (restante > 0) { int n = Math.min(buffer.length, restante); arquivo.readFully(buffer, 0, n); crc.update(buffer, 0, n); restante -= n; }
        return (int) crc.getValue() == checksum ? geracaoLida : -1;
    }

    private void escreverSlot(RandomAccessFile out, int slot, long novaGeracao, State s) throws IOException {
        // Invalida a cópia inativa antes de sobrescrevê-la; a ativa permanece válida.
        long base = CABECALHO + slot * tamanhoSlot(s.fat.length); out.seek(base); out.writeLong(0); out.getFD().sync();
        out.seek(base + 16);
        DataOutputStream saida = new DataOutputStream(new BufferedOutputStream(new OutputStream() {
            @Override public void write(int b) throws IOException { out.write(b); }
            @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); }
        }, 65536));
        for (int valor : s.fat) saida.writeInt(valor);
        Directory.escrever(saida, s.arquivos);
        saida.flush();
        long fim = out.getFilePointer();
        if (fim > base + tamanhoSlot(s.fat.length)) throw new IOException("Diretório excede a região reservada.");
        int tamanho = (int) (fim - base - 16);
        out.seek(base + 16); CRC32 crc = new CRC32(); byte[] buffer = new byte[65536];
        int restante = tamanho;
        while (restante > 0) { int n = Math.min(buffer.length, restante); out.readFully(buffer, 0, n); crc.update(buffer, 0, n); restante -= n; }
        out.seek(base + 8); out.writeInt(tamanho); out.writeInt((int) crc.getValue()); out.getFD().sync();
        out.seek(base); out.writeLong(novaGeracao); out.getFD().sync();
    }

    void salvar(State novo) throws IOException {
        if (!Files.isRegularFile(imagem)) throw new IOException("A imagem aberta foi removida ou substituída.");
        validar(novo, tamanhoBloco);
        // Valida o tamanho do diretório antes de tocar a cópia inativa.
        long tamanho = 4;
        for (FileEntry f : novo.arquivos) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) { out.writeUTF(f.getNome()); }
            tamanho += bytes.size() + 12;
        }
        if (tamanho > DIRETORIO_RESERVADO) throw new IOException("Diretório cheio.");
        escreverSlot(arquivo, 1 - slotAtivo, geracao + 1, novo);
        slotAtivo = 1 - slotAtivo; geracao++; estado = novo;
    }

    void escreverBloco(int indice, byte[] buffer, int tamanho) throws IOException {
        if (indice < 0 || indice >= quantidade || tamanho < 0 || tamanho > tamanhoBloco) throw new IOException("Bloco inválido.");
        arquivo.seek(getInicioDados() + (long) indice * tamanhoBloco);
        arquivo.write(buffer, 0, tamanho);
        // Bytes além do tamanho do documento nunca são retornados pela leitura.
    }
    void lerBloco(int indice, byte[] buffer, int tamanho) throws IOException {
        if (indice < 0 || indice >= quantidade || tamanho < 0 || tamanho > tamanhoBloco) throw new IOException("Bloco inválido.");
        arquivo.seek(getInicioDados() + (long) indice * tamanhoBloco); arquivo.readFully(buffer, 0, tamanho);
    }

    /** Mantém os índices dos blocos ao redimensionar; compactação é uma operação explícita. */
    void redimensionar(long capacidade) throws IOException { reorganizar(capacidade, false); }
    void desfragmentar() throws IOException { reorganizar(getCapacidade(), true); }

    private void reorganizar(long capacidade, boolean compactar) throws IOException {
        if (capacidade < TAMANHO_BLOCO || capacidade > CAPACIDADE_MAXIMA || capacidade % TAMANHO_BLOCO != 0) {
            throw new IOException("Capacidade deve ser múltipla de 4096 bytes, entre 4096 bytes e 10 GiB.");
        }
        int novaQuantidade = (int) (capacidade / tamanhoBloco);
        if (!compactar && novaQuantidade == quantidade) return;
        if (!Files.isRegularFile(imagem)) throw new IOException("A imagem aberta foi removida ou substituída.");
        int ocupados = 0, ultimo = -1;
        for (int i = 0; i < estado.fat.length; i++) if (estado.fat[i] != FAT.LIVRE) { ocupados++; ultimo = i; }
        if (ocupados > novaQuantidade) throw new IOException("Os documentos ocupam mais blocos que a capacidade solicitada.");
        if (!compactar && ultimo >= novaQuantidade) {
            throw new IOException("Há blocos ocupados além do novo limite. Desfragmente o HD antes de diminuir.");
        }
        State novo = new State(novaQuantidade);
        if (!compactar) {
            System.arraycopy(estado.fat, 0, novo.fat, 0, Math.min(quantidade, novaQuantidade));
            for (FileEntry f : estado.arquivos) novo.arquivos.add(new FileEntry(f.getNome(), f.getTamanho(), f.getBlocoInicial()));
        } else {
            int proximo = 0;
            for (FileEntry f : estado.arquivos) {
                int n = (int) Math.max(1, (f.getTamanho() + tamanhoBloco - 1) / tamanhoBloco);
                novo.arquivos.add(new FileEntry(f.getNome(), f.getTamanho(), proximo));
                for (int i = 0; i < n; i++, proximo++) novo.fat[proximo] = i + 1 == n ? FAT.FIM : proximo + 1;
            }
        }
        validar(novo, tamanhoBloco);
        long inicioAntigo = getInicioDados();
        long inicioNovo = CABECALHO + 2 * tamanhoSlot(novaQuantidade);
        Path temporario = Files.createTempFile(imagem.getParent(), "hd-", ".tmp");
        boolean publicada = false;
        try {
            try (RandomAccessFile out = new RandomAccessFile(temporario.toFile(), "rw")) {
                out.writeInt(MAGIC); out.writeInt(2); out.writeInt(tamanhoBloco); out.writeInt(novaQuantidade);
                out.writeLong(tamanhoSlot(novaQuantidade)); out.writeLong(inicioNovo);
                out.setLength(inicioNovo + capacidade);
                byte[] buffer = new byte[tamanhoBloco];
                for (int i = 0; i < estado.arquivos.size(); i++) {
                    FileEntry original = estado.arquivos.get(i);
                    int origem = original.getBlocoInicial(), destino = novo.arquivos.get(i).getBlocoInicial();
                    long restante = original.getTamanho();
                    while (restante > 0) {
                        int n = (int) Math.min(buffer.length, restante);
                        arquivo.seek(inicioAntigo + (long) origem * tamanhoBloco); arquivo.readFully(buffer, 0, n);
                        out.seek(inicioNovo + (long) destino * tamanhoBloco); out.write(buffer, 0, n);
                        origem = estado.fat[origem]; destino = novo.fat[destino]; restante -= n;
                    }
                }
                escreverSlot(out, 0, 1, novo); out.getFD().sync();
            }
            // Windows exige fechar o handle antes de substituir a imagem. A trava hd.lock continua ativa.
            arquivo.close();
            try {
                ImageReplacement.substituir(temporario, imagem);
                publicada = true;
            } finally {
                if (!Files.isRegularFile(imagem)) {
                    throw new IOException("A imagem anterior está preservada em " + ImageReplacement.backup(imagem)
                            + ". Feche e reabra o simulador para recuperá-la.");
                }
                arquivo = new RandomAccessFile(imagem.toFile(), "rw");
            }
            quantidade = novaQuantidade; estado = novo; slotAtivo = 0; geracao = 1;
        } finally {
            // A imagem anterior permanece intacta até a publicação atômica.
            if (!publicada) Files.deleteIfExists(temporario);
        }
    }

    static void validar(State s, int bs) throws IOException {
        BitSet usados = new BitSet(s.fat.length); Set<String> nomes = new HashSet<>();
        for (FileEntry f : s.arquivos) {
            validarNome(f.getNome());
            if (!nomes.add(f.getNome().toLowerCase(Locale.ROOT))) throw new IOException("Nome duplicado.");
            if (f.getTamanho() < 0 || f.getTamanho() > (long) s.fat.length * bs) throw new IOException("Tamanho inválido.");
            long necessarios = Math.max(1, (f.getTamanho() + bs - 1) / bs);
            int atual = f.getBlocoInicial();
            for (long i = 0; i < necessarios; i++) {
                if (atual < 0 || atual >= s.fat.length || usados.get(atual)) throw new IOException("Cadeia FAT inválida ou compartilhada.");
                usados.set(atual); atual = s.fat[atual];
            }
            if (atual != FAT.FIM) throw new IOException("Cadeia FAT incompatível com o tamanho.");
        }
        for (int i = 0; i < s.fat.length; i++) if (!usados.get(i) && s.fat[i] != FAT.LIVRE) throw new IOException("Bloco órfão na FAT.");
    }

    private void migrarVersaoUm(RandomAccessFile in) throws IOException {
        int bs = in.readInt(), n = in.readInt();
        if (!((bs == 4096 && n == 2560) || (bs == 64 && n == 256))) throw new IOException("Geometria antiga incompatível.");
        State antigo = new State(n);
        for (int i = 0; i < n; i++) antigo.fat[i] = in.readInt();
        antigo.arquivos.addAll(Directory.ler(in)); long inicio = in.getFilePointer();
        if (in.length() != inicio + (long) bs * n) throw new IOException("Imagem antiga truncada.");
        validar(antigo, bs);
        // Backup fica disponível sem substituir um backup pré-existente.
        Path backup = imagem.resolveSibling(bs == 64 ? "hd-16k.backup" : "hd-v1.backup");
        if (!Files.exists(backup)) Files.copy(imagem, backup);
        converter(antigo, bs, in, inicio);
    }

    private void migrarLegado(Path pasta) throws IOException {
        Path dados = pasta.resolve("disco.fat"), tabela = pasta.resolve("tabela.fat"), dir = pasta.resolve("diretorio.fat");
        if (!Files.isRegularFile(dados) || !Files.isRegularFile(tabela) || !Files.isRegularFile(dir)
                || Files.size(dados) != 16384 || Files.size(tabela) != 1024) throw new IOException("HD antigo incompleto ou inválido.");
        State antigo = new State(256);
        try (DataInputStream in = new DataInputStream(Files.newInputStream(tabela))) {
            for (int i = 0; i < 256; i++) antigo.fat[i] = in.readInt();
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(dir))) {
            antigo.arquivos.addAll(Directory.ler(in));
            if (in.read() != -1) throw new IOException("Diretório antigo inválido.");
        }
        validar(antigo, 64);
        try (RandomAccessFile in = new RandomAccessFile(dados.toFile(), "r")) { converter(antigo, 64, in, 0); }
    }

    private void converter(State antigo, int bs, RandomAccessFile in, long inicio) throws IOException {
        tamanhoBloco = TAMANHO_BLOCO; quantidade = QUANTIDADE_BLOCOS;
        State novo = new State(quantidade); int livre = 0;
        for (FileEntry f : antigo.arquivos) {
            int blocos = (int) Math.max(1, (f.getTamanho() + tamanhoBloco - 1) / tamanhoBloco);
            novo.arquivos.add(new FileEntry(f.getNome(), f.getTamanho(), livre));
            for (int i = 0; i < blocos; i++, livre++) novo.fat[livre] = i + 1 == blocos ? FAT.FIM : livre + 1;
        }
        publicarNova(novo, (out, inicioNovo) -> {
            byte[] buffer = new byte[bs];
            for (int i = 0; i < antigo.arquivos.size(); i++) {
                FileEntry f = antigo.arquivos.get(i), destino = novo.arquivos.get(i);
                long restante = f.getTamanho(), posicao = inicioNovo + (long) destino.getBlocoInicial() * tamanhoBloco;
                int atual = f.getBlocoInicial();
                while (restante > 0) {
                    int n = (int) Math.min(bs, restante); in.seek(inicio + (long) atual * bs); in.readFully(buffer, 0, n);
                    out.seek(posicao); out.write(buffer, 0, n); posicao += n; restante -= n; atual = antigo.fat[atual];
                }
            }
        });
    }

    static void validarNome(String nome) throws IOException {
        if (nome == null || nome.isBlank() || nome.length() > 255 || nome.equals(".") || nome.equals("..")
                || nome.chars().anyMatch(c -> Character.isISOControl(c) || c == '/' || c == '\\')) throw new IOException("Nome inválido (1 a 255 caracteres, sem barras).");
    }
    State copiarEstado() { return estado.copiar(); }
    State estadoAtual() { return estado; }
    public Path getCaminho() { return imagem; }
    public int getQuantidadeBlocos() { return quantidade; }
    public int getTamanhoBloco() { return tamanhoBloco; }
    public long getCapacidade() { return (long) quantidade * tamanhoBloco; }
    @Override public void close() throws IOException {
        try { if (arquivo != null) arquivo.close(); }
        finally { try { if (trava.isValid()) trava.release(); } finally { canalTrava.close(); } }
    }
}
