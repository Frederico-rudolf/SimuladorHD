package simuladorhd;

import java.io.IOException;
import java.nio.file.*;

/** Publicação da imagem com recuperação para sistemas que recusam substituir um destino existente. */
final class ImageReplacement {
    private ImageReplacement() { }
    interface Mover { void mover(Path origem, Path destino, CopyOption... opcoes) throws IOException; }
    private static final Mover NATIVO = (origem, destino, opcoes) -> Files.move(origem, destino, opcoes);
    static Path backup(Path imagem) { return imagem.resolveSibling("hd-replace.backup"); }

    static void recuperarSeAusente(Path imagem) throws IOException {
        Path backup = backup(imagem);
        if (!Files.exists(imagem) && Files.isRegularFile(backup)) {
            Files.move(backup, imagem, StandardCopyOption.ATOMIC_MOVE);
        }
    }
    /** Só chamar após validar e abrir a imagem publicada. Falha de limpeza não desfaz uma publicação. */
    static void limparBackup(Path imagem) {
        try { Files.deleteIfExists(backup(imagem)); }
        catch (IOException e) { /* Mantém o backup e tenta limpá-lo na próxima abertura validada. */ }
    }
    static void substituir(Path temporario, Path imagem) throws IOException { substituir(temporario, imagem, NATIVO); }

    static void substituir(Path temporario, Path imagem, Mover mover) throws IOException {
        Path backup = backup(imagem);
        if (Files.exists(backup)) throw new IOException("Há uma substituição pendente do HD. Feche e reabra o simulador antes de tentar novamente.");
        try {
            mover.mover(temporario, imagem, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return;
        } catch (FileAlreadyExistsException | AccessDeniedException recusouSubstituicao) {
            if (!Files.isRegularFile(imagem)) throw recusouSubstituicao;
            // Alguns sistemas Windows recusam a troca com destino existente.
            // Renomear o original preserva seus dados e permite publicar com destino ausente.
            try { mover.mover(imagem, backup, StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException e) {
                e.addSuppressed(recusouSubstituicao);
                throw new IOException("Não foi possível substituir a imagem (" + e.getClass().getSimpleName()
                        + "). O HD anterior foi mantido. Verifique se hd.fat está aberto em outro programa. Detalhes: "
                        + e.getMessage(), e);
            }
            try {
                mover.mover(temporario, imagem, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException falha) {
                try { mover.mover(backup, imagem, StandardCopyOption.ATOMIC_MOVE); }
                catch (IOException restauracao) {
                    falha.addSuppressed(restauracao);
                    throw new IOException("Não foi possível publicar o HD. A imagem anterior está preservada em "
                            + backup + ". Feche e reabra o simulador para recuperá-la.", falha);
                }
                throw falha;
            }
            limparBackup(imagem);
        }
    }
}
