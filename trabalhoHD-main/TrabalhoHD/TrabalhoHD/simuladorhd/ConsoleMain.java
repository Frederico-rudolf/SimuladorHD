package simuladorhd;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Scanner;

/** Alternativa para terminais sem ambiente gráfico. */
public final class ConsoleMain {
    private ConsoleMain() { }

    public static void executar(String pasta, long capacidade) {
        try (Scanner entrada = new Scanner(System.in); FileSystem sistema = new FileSystem(pasta, capacidade)) {
            while (true) {
                System.out.println("\nSIMULADOR DE HD — " + StorageSize.formatar(sistema.getCapacidade()));
                System.out.println("1 Criar | 2 Ler | 3 Alterar | 4 Excluir | 5 Listar");
                System.out.println("6 Espaço | 7 FAT | 8 Importar | 9 Exportar | 10 Redimensionar | 11 Desfragmentar | 0 Sair");
                System.out.print("Opção: ");
                if (!entrada.hasNextLine()) return;
                String opcao = entrada.nextLine();
                try {
                    switch (opcao) {
                        case "0": return;
                        case "1": {
                            String nome = ler(entrada, "Nome: ");
                            sistema.criarArquivo(nome, ler(entrada, "Conteúdo: "));
                            System.out.println("Arquivo criado.");
                            break;
                        }
                        case "2": {
                            String nome = ler(entrada, "Nome: ");
                            byte[] dados = sistema.lerPrevia(nome);
                            String texto = SimulatorUI.textoEditavel(dados);
                            System.out.println(texto == null ? "Arquivo binário; use Exportar." : texto);
                            if (sistema.getArquivo(nome).getTamanho() > dados.length) System.out.println("[Prévia limitada a 64 KiB. Use Exportar.]");
                            break;
                        }
                        case "3": {
                            String nome = ler(entrada, "Nome: ");
                            if (SimulatorUI.textoEditavel(sistema.lerBytes(nome)) == null) {
                                throw new IOException("Exporte o arquivo para editá-lo em um programa apropriado.");
                            }
                            sistema.alterarArquivo(nome, ler(entrada, "Novo conteúdo: "));
                            System.out.println("Arquivo alterado.");
                            break;
                        }
                        case "4": {
                            String nome = ler(entrada, "Nome: ");
                            if (ler(entrada, "Confirmar exclusão (S/N)? ").equalsIgnoreCase("S")) {
                                sistema.excluirArquivo(nome);
                                System.out.println("Arquivo excluído.");
                            }
                            break;
                        }
                        case "5": sistema.listarArquivos(); break;
                        case "6": sistema.mostrarEspaco(); break;
                        case "7": sistema.mostrarFAT(); break;
                        case "8": sistema.importarArquivo(Path.of(ler(entrada, "Caminho do arquivo no computador: "))); break;
                        case "9": {
                            String nome = ler(entrada, "Nome no HD: ");
                            sistema.exportarArquivo(nome, Path.of(ler(entrada, "Caminho de destino (novo arquivo): ")));
                            break;
                        }
                        case "10": {
                            String valor = ler(entrada, "Nova capacidade: ");
                            StorageSize.Unit unidade = StorageSize.Unit.valueOf(ler(entrada, "Unidade (KB, MB ou GB): ").trim().toUpperCase(java.util.Locale.ROOT));
                            sistema.redimensionar(StorageSize.converter(valor, unidade));
                            System.out.println("HD redimensionado."); break;
                        }
                        case "11": {
                            if (ler(entrada, "Confirmar desfragmentação (S/N)? ").equalsIgnoreCase("S")) {
                                sistema.desfragmentar(); System.out.println("HD desfragmentado.");
                            }
                            break;
                        }
                        default: System.out.println("Opção inválida.");
                    }
                } catch (IOException | IllegalArgumentException e) {
                    System.out.println("Operação não concluída: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("Erro ao abrir o HD: " + e.getMessage());
        }
    }

    private static String ler(Scanner entrada, String mensagem) throws IOException {
        System.out.print(mensagem);
        if (!entrada.hasNextLine()) throw new IOException("Entrada encerrada.");
        return entrada.nextLine();
    }
}
