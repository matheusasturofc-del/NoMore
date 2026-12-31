# NoMore

App Android que bloqueia sites de pornografia, hentai e gore por uma VPN local e só deixa ser
desinstalado com a senha criada na primeira abertura.

## Como funciona

- **Bloqueio:** uma VPN dentro do próprio celular recebe apenas as consultas de DNS. Domínios bloqueados
  recebem "não existe"; o resto do tráfego segue direto pela rede. Vale para todos os navegadores e apps.
- **Listas:** cerca de 1,18 milhão de domínios já vêm no APK, então o bloqueio funciona desde o primeiro
  minuto. As listas são baixadas de novo toda semana, no Wi-Fi.
- **Segunda camada:** as consultas permitidas vão para o DNS familiar da Cloudflare (`1.1.1.3`), que também
  filtra conteúdo adulto. Se ele não responder, o app usa o DNS da rede.
- **Palavras-chave:** endereços com termos como `porn` e `hentai`, e os finais `.xxx`, `.porn`, `.sex` e
  `.adult`, são bloqueados mesmo fora das listas.
- **Contra desvios:** servidores públicos de DNS criptografado (Google, Cloudflare e outros) são bloqueados.
- **Privacidade:** o app não guarda os sites acessados, só um contador. Não há servidor do NoMore.

### Fontes

| Lista | Conteúdo |
|---|---|
| [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (porn-only) | Pornografia |
| [OISD NSFW](https://oisd.nl) | Pornografia, hentai, conteúdo chocante |
| [HaGeZi NSFW](https://github.com/hagezi/dns-blocklists) | Conteúdo adulto |
| [Block List Project](https://github.com/blocklistproject/Lists) (porn) | Pornografia |
| [Sinfonietta/hostfiles](https://github.com/Sinfonietta/hostfiles) | Pornografia |
| [ShadowWhisperer/BlockLists](https://github.com/ShadowWhisperer/BlockLists) (Adult, Shock) | Adulto e gore |
| [dibdot/DoH-IP-blocklists](https://github.com/dibdot/DoH-IP-blocklists) | DNS criptografado (desvio) |

Cada lista tem a sua licença; confira-as antes de distribuir o app.

## Instalação

1. Instale o APK e abra o NoMore. O Android não deixa um app rodar antes da primeira abertura.
2. Crie a senha. **Não há recuperação.**
3. Autorize a VPN, o administrador do dispositivo e a acessibilidade.
4. Toque em **Concluir e trancar com a senha**.

Se aparecer "Configuração restrita", abra os dados do app, toque nos três pontos e escolha
**Permitir configurações restritas**. O Android exige isso para apps de fora da Play Store.

Nas configurações de VPN, ligue **VPN sempre ativa** e deixe **Bloquear conexões sem VPN** desligado:
essa opção corta todo o tráfego que não passa pela VPN, e por esta só passa o DNS.

### Se o Android recusar a instalação

Desde 30 de setembro de 2026 o Brasil exige desenvolvedores verificados. Um app não registrado ainda pode ser
instalado pelo fluxo avançado do Android ou por cabo, com `adb install app-release.apk`
([detalhes](https://developer.android.com/developer-verification)).

## O que a senha protege

| | Modo normal | Modo reforçado |
|---|---|---|
| Desinstalar, forçar parada, limpar dados | Pede a senha | Bloqueado pelo Android |
| Desligar ou trocar a VPN | Pede a senha | Bloqueado pelo Android |
| Modo de segurança | **Permite remover** | Bloqueado pelo Android |
| Computador com adb | **Permite remover** | Bloqueado pelo Android |
| Restaurar o celular de fábrica | Remove | Remove |

O modo normal lê as telas de Configurações para pedir a senha a tempo. Ele reconhece os botões em português,
inglês e espanhol; fabricantes com telas muito diferentes podem exigir ajustes em `GuardPolicy.kt`.

### Modo reforçado

Transforma o NoMore em dono do aparelho. Com a depuração USB ligada e **todas as contas removidas do celular**
(ou logo após restaurá-lo de fábrica), depois de instalar:

```
adb shell dpm set-device-owner com.nomore.app/.AdminReceiver
```

Desinstalar pela tela de ajustes do NoMore, com a senha, desfaz esse modo. Se a senha for perdida, a única saída
é restaurar o celular de fábrica, o que o app não impede de propósito.

## Limites

- O bloqueio é por domínio. Ele não separa conteúdo adulto dentro do Reddit, X, Telegram ou busca de imagens.
  Para esses, use **Bloquear mais um site** e bloqueie o serviço inteiro.
- Outros perfis do Android, como o perfil de trabalho, têm a própria VPN e não são cobertos.
- O Android permite uma VPN por vez, então o NoMore não funciona junto com outra.
- Um **DNS particular** fixo nas configurações pode passar por fora do bloqueio; o app avisa quando encontra um.

## Desenvolvimento

Requer JDK 17+ e o SDK do Android 36.

```
./gradlew testDebugUnitTest      # testes
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
python3 tools/build_blocklist.py # atualiza a lista que vem no APK
```

Para assinar com a sua chave, crie `keystore.properties` na raiz com `storeFile`, `storePassword`, `keyAlias` e
`keyPassword`. Sem ele, o APK usa a chave de debug. O Android só aceita atualizações assinadas com a mesma chave.
