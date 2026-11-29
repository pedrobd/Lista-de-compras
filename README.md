# Lista Falada

Lista de compras para Android que lê os itens um a um em voz alta e avança quando confirmas,
com o **ecrã bloqueado e o telemóvel no bolso**. Sem IA, sem servidor, sem conta: só APIs do Android.

> **Estado: Fase 1 (prova de conceito).** Lista fixa de 5 itens. O objetivo é provar que num Xiaomi
> (HyperOS/MIUI) a app aguenta 10+ minutos com o ecrã bloqueado sem ser morta pelo sistema.

## Como funciona

A app faz-se passar por um **leitor de música ativo**:

| Peça | Para quê |
|---|---|
| Serviço em primeiro plano (`mediaPlayback` + `microphone`) | O sistema não o mata com o ecrã bloqueado |
| `MediaSession` sempre em PLAYING + áudio silencioso em loop | As teclas dos auriculares e de volume chegam à app |
| `VolumeProvider` (volume remoto) | As teclas de volume deixam de mudar o volume e passam a ser comandos |
| `TextToSpeech` pt-PT | Lê os itens |
| `SpeechRecognizer` (no dispositivo quando há) | "Toca e fala": ouve ~5 s e interpreta o comando |
| Registo em ficheiro + `ApplicationExitInfo` | Para saber se o sistema matou a app |

### Controlos com o ecrã bloqueado

| Entrada | Ação |
|---|---|
| Volume + | Feito (configurável) |
| Volume − | Toca e fala (configurável) |
| Auricular: seguinte | Feito |
| Auricular: anterior | Repetir |
| Auricular: play/pausa / botão do fio | Pausa / continuar |
| Auricular: volume + / − (volume absoluto Bluetooth) | Feito / Repetir (desligável em Configurar) |
| Notificação / ecrã de bloqueio | Feito · Saltar · Não há |

Muitos auriculares Bluetooth mudam o volume diretamente (volume absoluto AVRCP), sem passar pela MediaSession.
Para esses, a app vê o volume multimédia mudar durante a sessão, trata isso como comando e repõe o volume
(`Prefs.HEADSET_VOLUME_UP/DOWN`). Se o volume estiver no máximo ou no mínimo ao começar, a app afasta-o 1 nível,
para os dois botões funcionarem. A alternativa é configurar os gestos na app dos auriculares para "faixa seguinte/anterior".

Há um intervalo mínimo de 400 ms entre teclas (`Prefs.KEY_DEBOUNCE_MS`), e manter uma tecla carregada só conta uma vez.
O mapeamento por defeito das teclas de volume está em `Prefs.DEFAULT_VOLUME_UP/DOWN` e pode ser trocado em **Configurar › Teclas de volume**.

### Comandos de voz ("toca e fala")

| Diz | Faz |
|---|---|
| feito, já está, tenho, ok, próximo, siga | marca como feito |
| salta, depois, passa | manda o item para o fim |
| não há, não tem, esgotado | marca como em falta |
| repete, outra vez | repete o item |
| quantos faltam, o que falta | diz quantos e quais faltam |
| volta, desfaz | desfaz a última ação |
| adiciona X, acrescenta X | junta X ao fim da fila |

Se não perceber, diz "Não percebi." e não volta a ouvir sozinha.

## Compilar e instalar

Requisitos: **Android Studio** recente (ou JDK 17+ e Android SDK com a plataforma 36).

### Android Studio
1. *File › Open* e escolhe a pasta do projeto.
2. Deixa o Gradle sincronizar.
3. No telemóvel ativa as **Opções de programador** (Definições › Sobre o telemóvel › toca 7× em "Versão do SO") e depois:
   - **Depuração USB**: ligado
   - **Instalar via USB**: ligado (na Xiaomi pede cartão SIM e conta Mi)
   - **Depuração USB (definições de segurança)**: ligado (opcional)
4. Liga o cabo, aceita a chave RSA no telemóvel e carrega em ▶ *Run*.

### Linha de comandos (adb)
```bash
./gradlew assembleDebug
```
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Para ver o registo ao vivo (além do ecrã "Registo" da app):
```bash
adb logcat -s ListaFalada
```
Para tirar o ficheiro de registo do telemóvel:
```bash
adb exec-out run-as pt.listafalada.app cat files/diagnostico.log > diagnostico.log
```
Testes unitários (lógica da fila e dos comandos):
```bash
./gradlew testDebugUnitTest
```

## Checklist de testes (Fase 1)

Antes de cada teste: **Registo › Limpar**, faz a **Configuração** toda e ajusta o volume multimédia
(durante a sessão as teclas de volume são da app).

**A. Sobrevivência: ecrã bloqueado 10 min no bolso**
- [ ] Começar → bloqueia → bolso → espera 10–15 min → carrega em volume + → ouves "Próximo: …"?
- [ ] No Registo há um "Batimento" por minuto sem buracos?
- [ ] Não aparece "Saída anterior do processo" nem um novo "Processo iniciado" a meio?
- [ ] Repete com a poupança de bateria do sistema ligada.

**B. Sem auriculares (altifalante)**
- [ ] Volume + = feito, com o ecrã bloqueado.
- [ ] Volume − = bip + "toca e fala", com o ecrã bloqueado.
- [ ] Dois toques rápidos no volume + avançam só 1 item (debounce)?
- [ ] Carregar 2× no volume − abre a câmara? Se sim: desativa o atalho ou troca as teclas.
- [ ] No fim ("Pronto, tens tudo.") o volume volta a funcionar normalmente.

**C. Com auriculares Bluetooth**
- [ ] Seguinte = feito, anterior = repetir, play/pausa = pausa/continuar.
- [ ] As teclas de volume dos auriculares/telemóvel continuam a ser comandos?
- [ ] O "toca e fala" ouve-te? (o microfone usado é o do telemóvel, que está no bolso; ver riscos)
- [ ] Desligar e voltar a ligar os auriculares a meio não estraga a sessão.

**D. "Toca e fala"**
- [ ] Em silêncio: "feito", "não há", "salta", "repete", "quantos faltam", "volta", "adiciona atum".
- [ ] Com barulho (corredor do supermercado / música alta em casa).
- [ ] Ficar calado → "Não percebi." e não volta a ouvir.
- [ ] Com o ecrã **bloqueado**: funciona? Se não, o Registo mostra o código de erro (ver "Limitação").
- [ ] Em modo avião (só offline): funciona? Se der `NETWORK`/`LANGUAGE_UNAVAILABLE`, falta o pacote offline pt-PT.

**E. Notificação no ecrã de bloqueio**
- [ ] Aparece "Lista de compras: 2 de 5 — Leite" (ou o leitor multimédia com o item).
- [ ] Os botões Feito / Saltar / Não há funcionam sem desbloquear?

Depois de cada teste: **Registo › Partilhar** e envia-me o texto.

## Limitação: reconhecimento de voz com o ecrã bloqueado (Android 14+)

- Desde o Android 11, uma app só usa o microfone em segundo plano se tiver um **serviço em primeiro plano do tipo
  `microphone` iniciado com a app à vista**. No Android 14+ esse serviço exige ainda a permissão `RECORD_AUDIO` já
  concedida e **não pode ser iniciado a partir do segundo plano**.
- A Lista Falada cumpre isso: o serviço arranca quando carregas em "Começar" (com a app aberta), com o tipo
  `microphone`. Por isso, **em teoria**, o `SpeechRecognizer` pode ser iniciado a partir do serviço com o ecrã bloqueado.
- **O que é incerto:** quem grava o áudio é o serviço de reconhecimento (app Google / Android System Intelligence),
  noutro processo, que herda a autorização da nossa app. Isto funciona em muitos telemóveis, mas não é garantido
  em todos, e a HyperOS tem um gestor de permissões próprio. Só o teste no teu Xiaomi responde a isto. O Registo mostra o erro exato
  (`INSUFFICIENT_PERMISSIONS`, `AUDIO`, `CLIENT`…).
- **Se não funcionar com o ecrã bloqueado**, a melhor alternativa é usar **só teclas**: volume + = feito e
  auriculares (seguinte/anterior/play), com Saltar e Não há na notificação. A voz fica para quando o ecrã está
  ligado. A alternativa de último recurso seria um reconhecedor offline embutido (ex.: Vosk), que grava no nosso
  próprio processo, mas isso sai de "só APIs do Android".

## Riscos conhecidos no Xiaomi (HyperOS/MIUI)

1. **Gestor de bateria/“limpeza”**: mesmo com o serviço em primeiro plano, a MIUI pode matar apps sem
   "Início automático" e sem "Sem restrições" na poupança de bateria. "Limpar tudo" nas recentes mata a app se
   ela não estiver fixada com o cadeado.
2. **Teclas de volume com o ecrã desligado**: a MIUI altera o tratamento das teclas (2× volume − abre a câmara;
   em alguns modelos as teclas com o ecrã desligado só funcionam se houver música a tocar). O áudio silencioso
   serve para isto, mas pode não chegar.
3. **Controlos multimédia do ecrã de bloqueio**: a HyperOS tem um leitor próprio no ecrã de bloqueio e pode mostrar
   só anterior/play/seguinte (anterior = repetir, seguinte = feito), sem "Saltar" e "Não há".
4. **Notificações no ecrã de bloqueio**: desligadas por defeito para muitas apps; e há a permissão MIUI
   "Mostrar no ecrã de bloqueio" em "Outras permissões".
5. **Microfone em segundo plano**: a MIUI pode bloquear ou pedir confirmação; ver a limitação acima.
6. **Microfone com auriculares Bluetooth**: o reconhecedor usa o microfone do telemóvel (no bolso) e não o dos
   auriculares. Usar o microfone dos auriculares (Bluetooth SCO) é possível mas baixa a qualidade do som e
   interrompe o áudio; fica para avaliar depois dos testes.
7. **ROMs chinesas sem Google**: sem app Google pode não haver motor de voz pt-PT nem reconhecedor.
8. **Volume da voz**: durante a sessão as teclas de volume são da app; ajusta o volume multimédia antes de começar.
   (Na Fase 2: definição de volume e velocidade da voz.)
9. **Bateria**: wake lock parcial e áudio contínuo gastam mais bateria (limite de 3 h por sessão).

## Estrutura

```
app/src/main/java/pt/listafalada/app/
├── ListaFaladaApp.kt        canal de notificação, motivos de saídas anteriores
├── log/AppLog.kt            registo com timestamps em files/diagnostico.log
├── session/                 lógica pura (testada na JVM): fila, comandos de voz, frases
├── service/
│   ├── ListaService.kt      serviço em 1.º plano, MediaSession, teclas, notificação, audio focus
│   ├── Speaker.kt           TextToSpeech pt-PT
│   ├── VoiceListener.kt     SpeechRecognizer (no dispositivo → normal)
│   └── SilentPlayer.kt      áudio "silencioso" em loop
├── settings/Prefs.kt        mapeamento das teclas, primeira abertura
└── ui/                      Compose: principal, configuração Xiaomi, registo
```

## Fase 2 (planeada)

Ditar ou escrever a lista em casa, ordenar pelas secções do supermercado (aprendendo correções), passar
o que não havia para a próxima lista, definições de voz/teclas e resumo final. Persistência local com Room/DataStore.
