# Transportes

App Android para andar de transportes públicos em Lisboa e na margem sul do Tejo. Não é oficial, é de código aberto e não comercial.

**Estado:** protótipo 0.3.

## O que faz

- Mapa com estações de metro, comboio, metro de superfície e barco. As paragens de autocarro aparecem ao aproximar.
- Próximas partidas ao tocar numa paragem, com tempo real quando existe.
- Pesquisa de A para B por paragem, morada, ponto no mapa ou localização atual, com hora de partida ou de chegada.
- Escolher só certos operadores, por exemplo Carris Metropolitana e Fertagus.
- Preferir trajetos com menos caminhada.
- Detalhe do trajeto e desenho no mapa.
- Carreiras: partidas numa paragem e percurso no mapa.
- Guardar trajetos, carreiras e paragens com tags, e filtrar por tag. Fica tudo num ficheiro no telemóvel, sem conta.

Operadores: Carris, Metropolitano de Lisboa, CP, Fertagus, Metro Transportes do Sul, Carris Metropolitana e Transtejo Soflusa. A lista está em `data/Region.kt`; trajetos que usem outros operadores são retirados.

Ainda não faz: funcionar sem internet.

## Compilar

Precisa de JDK 17 ou mais recente e do Android SDK 37.1.

```
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

## Antes de publicar

As [regras do Transitous](https://transitous.org/api/) exigem código aberto, uso não comercial, atribuição visível e um contacto em cada pedido. O contacto está em `gradle.properties` (`transitousContact`); quem fizer uma versão própria deve trocá-lo pelo seu.

Acima de cerca de 720 pesquisas de trajeto por dia, é preciso combinar com a equipa do Transitous.

## Dados e bibliotecas

- Horários e trajetos: [Transitous](https://transitous.org/sources/), com o motor [MOTIS](https://github.com/motis-project/motis)
- Mapa: [OpenFreeMap](https://openfreemap.org), © OpenMapTiles, dados © colaboradores do [OpenStreetMap](https://www.openstreetmap.org/copyright)
- [MapLibre Native](https://github.com/maplibre/maplibre-native), Jetpack Compose, OkHttp

## Licença

[GPL 3.0](LICENSE). Os dados dos operadores e do mapa têm as suas próprias licenças.
