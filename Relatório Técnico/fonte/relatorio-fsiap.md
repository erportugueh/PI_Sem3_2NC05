---
title: "Relatório Técnico — FSIAP, Sprint 3"
subtitle: "ShopRobot · Equipa 2NC05 · USFA01, USFA02 e USFA03"
lang: pt-PT
---

**Nota sobre a reprodutibilidade.** Todos os valores numéricos deste relatório são produzidos pelo módulo de cálculo `pt.ipp.isep.dei.shoprobot.planning.fsiap` (Planning App). Os resultados exportados (CSV, NFR03) e os gráficos (SVG, NFR05) estão em `output/usfa01`, `output/usfa02` e `output/usfa03`. Os casos de teste da Secção 4 de cada US estão implementados como testes unitários JUnit (TDD) com os mesmos valores. Os dados das viagens e da frota vêm dos ficheiros exportados pela USLP18 (`data/uslp18/`): rotas com os pontos *point on surface* das lojas, dos elevadores e dos locais de entrega (USLP07/USEI06), sub-encomendas, robôs e estações.

# USFA01 — Consumo energético e bateria durante uma entrega

## 1. Modelo físico e hipóteses simplificadoras

O modelo descreve a dinâmica longitudinal, o balanço energético e o comportamento elétrico do ShopRobot durante uma entrega, para as configurações *standard* (sem refrigeração) e refrigerada.

- **Piso horizontal.** Todos os percursos são feitos em pisos nivelados. As mudanças de piso são asseguradas pelos elevadores do edifício: o robô não realiza trabalho gravítico e consome apenas a potência auxiliar (e de refrigeração) enquanto espera.
- **Velocidade de cruzeiro constante** $v \in \{0.5;\ 1.0;\ 1.5\}\ \text{m/s}$. Os transitórios de aceleração e travagem são desprezados no balanço global.
- **Resistência aerodinâmica desprezável** (justificada por ordem de grandeza na Secção 6.1).
- **Rendimento constante** do conjunto motor + transmissão, $\eta_m = 0.80$.
- **Potências constantes por estado:** $P_{aux} = 30\ \text{W}$ (eletrónica, sensores, ecrã, LED). $P_{cold}$ é calculado na USFA02 e vale $0\ \text{W}$ nos robôs *standard*.
- **Bateria idealizada:** força eletromotriz constante em série com uma resistência interna equivalente. Despreza-se a variação da f.e.m. com o estado de carga e os efeitos térmicos.
- **Trajetos retilíneos** entre pontos consecutivos da rota (como na USLP17). A distância horizontal é calculada a partir das coordenadas WGS 84 dos pontos *point on surface*.

## 2. Parâmetros de referência (SI)

| Grandeza | Símbolo | Valor (SI) | Origem |
|---|---|---|---|
| Massa do robô vazio (standard / refrigerado) | $m_r$ | 35 kg / 45 kg | Proposto |
| Massa da carga | $m_c$ | 0 a 30 kg (frota USLP18: máx. 25 kg) | USLP08 / USLP18 |
| Aceleração gravítica | $g$ | 9.81 m/s² | Constante |
| Velocidades de cruzeiro | $v$ | 0.5; 1.0; 1.5 m/s | Proposto |
| Coef. de resistência ao rolamento (cerâmica / vinil / alcatifa) | $C_{rr}$ | 0.010 / 0.015 / 0.030 | Proposto |
| Rendimento motor + transmissão | $\eta_m$ | 0.80 | Proposto |
| Potência auxiliar | $P_{aux}$ | 30 W | Proposto |
| Célula Li-ion (f.e.m. / capacidade / resistência interna) | $\varepsilon_c;\ Q_c;\ r_c$ | 3.6 V; 3.0 Ah; 0.030 Ω | Proposto |
| Configuração do *pack* | $N_s \times N_p$ | 7s10p (25.2 V; 756 Wh) | Proposto |
| Reserva mínima no regresso | — | 20 % | Proposto |
| Tempos de espera (loja / mudança de piso / entrega) | $t_{wait}$ | 600 s / 300 s / 600 s | USLP12 |
| Tensão GPIO do Pico / corrente por LED | $V_{GPIO};\ I_{LED}$ | 3.3 V; 0.010 A | Proposto |
| Tensão direta dos LED (vermelho / amarelo / verde) | $V_f$ | 2.0 / 2.1 / 2.2 V | Proposto |
| Raio médio da Terra | $R_T$ | 6 371 000 m | Constante |

## 3. Dedução das expressões

### 3.1 Dinâmica do movimento e potência elétrica

Num plano horizontal sem aceleração ($\sum F_x = 0$, $\sum F_y = 0$), a reação normal equilibra o peso:

$$N = (m_r + m_c)\,g \qquad [\text{N}]$$

A resistência ao rolamento é proporcional à força normal:

$$F_{rr} = C_{rr}\,N = C_{rr}\,(m_r + m_c)\,g \qquad [\text{N}]$$

A potência mecânica útil a velocidade constante é $P_{mec} = F_{rr}\,v$. Com $\eta_m = P_{mec}/P_{mot}$, a potência elétrica de tração é $P_{mot} = \dfrac{F_{rr}\,v}{\eta_m}$. Somando os consumos auxiliar e de refrigeração:

$$P_{el} = \frac{F_{rr}\,v}{\eta_m} + P_{aux} + P_{cold} \qquad [\text{W}]$$

Num segmento de comprimento $\Delta d$ percorrido em $\Delta t = \Delta d / v$, a energia por metro é:

$$e_m = \frac{\Delta E}{\Delta d} = \frac{P_{el}\,\Delta t}{\Delta d} = \frac{P_{el}}{v} = \frac{F_{rr}}{\eta_m} + \frac{P_{aux} + P_{cold}}{v} \qquad [\text{J/m}]$$

### 3.2 Decomposição da viagem e energia total

A viagem é decomposta em segmentos retilíneos entre os pontos da rota exportada (estação → elevador → lojas → elevador → local de entrega → regresso à estação). A distância horizontal entre dois pontos $(\lambda_1, \varphi_1)$ e $(\lambda_2, \varphi_2)$ é obtida pela aproximação equiretangular, com erro desprezável para distâncias de centenas de metros:

$$\Delta x = R_T\,\Delta\lambda\,\cos\varphi_m, \qquad \Delta y = R_T\,\Delta\varphi, \qquad d_i = \sqrt{\Delta x^2 + \Delta y^2} \qquad [\text{m}]$$

com os ângulos em radianos e $\varphi_m$ a latitude média. Os tempos de espera vêm da USLP12: 10 min em cada loja, 5 min por mudança de piso e 10 min no local de entrega. A energia elétrica da viagem é:

$$E_{trip} = \sum_{\text{segmentos}} P_{el}\,\frac{d_i}{v} + (P_{aux} + P_{cold})\,t_{wait} \qquad [\text{J}]$$

### 3.3 Modelo elétrico da bateria (7s10p)

- **F.e.m. do *pack*:** as tensões das células em série somam-se, $\varepsilon_{pack} = N_s\,\varepsilon_c$.
- **Resistência interna:** cada ramo tem $N_s\,r_c$; com $N_p$ ramos iguais em paralelo,

$$r_{pack} = \frac{N_s\,r_c}{N_p} \qquad [\Omega]$$

- **Corrente, tensão nos terminais e perdas de Joule.** Pela lei de Ohm generalizada, $V_{term} = \varepsilon_{pack} - I\,r_{pack}$. Como $P_{el} = V_{term}\,I$:

$$P_{el} = (\varepsilon_{pack} - I\,r_{pack})\,I \iff r_{pack}\,I^2 - \varepsilon_{pack}\,I + P_{el} = 0$$

Escolhendo a raiz de menor corrente (regime normal de funcionamento):

$$I = \frac{\varepsilon_{pack} - \sqrt{\varepsilon_{pack}^2 - 4\,r_{pack}\,P_{el}}}{2\,r_{pack}} \qquad [\text{A}], \qquad P_{Joule} = I^2\,r_{pack} \qquad [\text{W}]$$

- **Viabilidade.** A energia química retirada é $E_{chem} = E_{trip} + E_{Joule}$, com $E_{Joule} = \sum P_{Joule}\,\Delta t$. Partindo de $E_0 = \text{SoC}_0 \cdot E_{pack,max}$, com $E_{pack,max} = \varepsilon_{pack}\,Q_{pack}$, a viagem só é viável se

$$E_{rem} = E_0 - E_{chem} \;\ge\; 0.20\,E_{pack,max}$$

Caso contrário, é indicada a ação **"Return to Base Station"**.

### 3.4 Resistências dos LED do Raspberry Pi Pico

Pela lei das malhas no circuito GPIO → resistência → LED:

$$V_{GPIO} - R_{LED}\,I_{LED} - V_f = 0 \;\Longrightarrow\; R_{LED} = \frac{V_{GPIO} - V_f}{I_{LED}} \qquad [\Omega]$$

Escolhido o valor normalizado E12 imediatamente superior ($R_{E12} \ge R_{LED}$, para não exceder 10 mA), a corrente real e a potência dissipada são:

$$I_{real} = \frac{V_{GPIO} - V_f}{R_{E12}}, \qquad P_R = I_{real}^2\,R_{E12} = \frac{(V_{GPIO} - V_f)^2}{R_{E12}} \qquad [\text{W}]$$

## 4. Verificação manual dos casos de teste (TDD)

Os valores seguintes são os esperados nos testes `Usfa01TddTest` e `Usfa01TripTddTest`.

**Caso 1 — Potência e energia por metro.** Robô *standard* ($m_r = 35$ kg), $m_c = 30$ kg, cerâmica ($C_{rr} = 0.010$), $v = 1.0$ m/s, $P_{cold} = 0$:

$$F_{rr} = 0.010 \times (35 + 30) \times 9.81 = 6.3765\ \text{N}$$

$$P_{el} = \frac{6.3765 \times 1.0}{0.80} + 30 + 0 = 7.970625 + 30 = 37.970625\ \text{W}, \qquad e_m = \frac{37.970625}{1.0} = 37.970625\ \text{J/m}$$

**Caso 2 — Pior caso mecânico.** Robô refrigerado ($m_r = 45$ kg), $m_c = 30$ kg, alcatifa ($C_{rr} = 0.030$), $v = 1.5$ m/s. O teste usa $P_{cold} = 50$ W como valor de entrada arbitrário; nos gráficos e no CSV usa-se o valor calculado na USFA02.

$$F_{rr} = 0.030 \times 75 \times 9.81 = 22.0725\ \text{N}, \qquad P_{el} = \frac{22.0725 \times 1.5}{0.80} + 30 + 50 = 41.3859375 + 80 = 121.3859375\ \text{W}$$

$$e_m = \frac{121.3859375}{1.5} = 80.923958\ \text{J/m}$$

Com o $P_{cold}$ de referência da USFA02 (compressor, 28.2062 W): $P_{el} = 41.3859 + 30 + 28.2062 = 99.5922$ W e $e_m = 66.3948$ J/m, que são os valores no CSV `usfa01-step-energy-calibration.csv`.

**Caso 3 — *Pack* 7s10p.** $N_s = 7$, $N_p = 10$, $\varepsilon_c = 3.6$ V, $Q_c = 3.0$ Ah, $r_c = 0.030$ Ω.

$$\varepsilon_{pack} = 7 \times 3.6 = 25.2\ \text{V}, \qquad r_{pack} = \frac{7 \times 0.030}{10} = 0.021\ \Omega, \qquad Q_{pack} = 10 \times 3.0 = 30\ \text{Ah}$$

$$E_{pack,max} = 25.2 \times 30 = 756\ \text{Wh} = 2\,721\,600\ \text{J}; \qquad \text{reserva mínima} = 0.20 \times 2\,721\,600 = 544\,320\ \text{J}\ (151.2\ \text{Wh})$$

Descarga com $P_{el} = 121.3859375$ W:

$$I = \frac{25.2 - \sqrt{25.2^2 - 4 \times 0.021 \times 121.3859375}}{2 \times 0.021} = \frac{25.2 - \sqrt{635.04 - 10.196419}}{0.042} = \frac{25.2 - 24.996871}{0.042} \approx 4.8364\ \text{A}$$

$$V_{term} = 25.2 - 4.8364 \times 0.021 \approx 25.0984\ \text{V}, \qquad P_{Joule} = 4.8364^2 \times 0.021 \approx 0.4912\ \text{W}$$

**Caso 4 — Resistências dos LED** ($V_{GPIO} = 3.3$ V, $I_{LED} = 0.010$ A):

| LED | $V_f$ (V) | $R_{LED}$ (Ω) | $R_{E12}$ (Ω) | $I_{real}$ (mA) | $P_R$ (mW) |
|---|---|---|---|---|---|
| Vermelho | 2.0 | $\frac{3.3-2.0}{0.010} = 130$ | 150 | $\frac{1.3}{150} = 8.667$ | $\frac{1.3^2}{150} = 11.267$ |
| Amarelo | 2.1 | $\frac{3.3-2.1}{0.010} = 120$ | 120 | $\frac{1.2}{120} = 10.000$ | $\frac{1.2^2}{120} = 12.000$ |
| Verde | 2.2 | $\frac{3.3-2.2}{0.010} = 110$ | 120 | $\frac{1.1}{120} = 9.167$ | $\frac{1.1^2}{120} = 10.083$ |

A potência dissipada (≈ 10 mW) é muito inferior à de uma resistência de 1/4 W.

**Caso 5 — Arrasto e energia de uma viagem com espera** (`dragForceN`, `tripEnergyJ`):

$$F_{drag} = \tfrac{1}{2} \times 1.2 \times 1.0 \times 0.4 \times 1.5^2 = 0.54\ \text{N}$$

Robô *standard*, 30 kg, cerâmica, um segmento de 100 m a 1.0 m/s e 600 s de espera:

$$E_{trip} = 37.970625 \times \frac{100}{1.0} + 30 \times 600 = 3797.0625 + 18\,000 = 21\,797.0625\ \text{J}$$

**Caso 6 — Distância entre pontos** ($\varphi \approx 41.18^\circ$):

$$\Delta\varphi = 0.001^\circ \Rightarrow d = 6\,371\,000 \times 0.001 \times \frac{\pi}{180} = 111.1949\ \text{m}, \qquad \Delta\lambda = 0.001^\circ \Rightarrow d = 111.1949 \times \cos 41.18^\circ = 83.6903\ \text{m}$$

**Caso 7 — Viagem completa, bateria e decisão.** Estação → loja (0.001° a norte) → entrega (de volta junto à estação) → estação, no mesmo piso. Robô *standard*, $m_c = 25$ kg, vinil, $v = 1.0$ m/s, $P_{cold} = 0$:

- distância $d = 2 \times 111.1949 = 222.3899$ m; $t_{mov} = 222.39$ s; $t_{wait} = 600 + 600 = 1200$ s;
- $F_{rr} = 0.015 \times 60 \times 9.81 = 8.829$ N $\Rightarrow E_{tração} = \dfrac{8.829 \times 222.3899}{0.80} = 2454.35$ J;
- $E_{aux} = 30 \times (222.39 + 1200) = 42\,671.70$ J;
- em andamento $P_{el} = 8.829/0.80 + 30 = 41.03625$ W $\Rightarrow I = 1.63064$ A; parado $P_{el} = 30$ W $\Rightarrow I = 1.19166$ A;
- $E_{Joule} = 1.63064^2 \times 0.021 \times 222.39 + 1.19166^2 \times 0.021 \times 1200 = 12.418 + 35.785 = 48.203$ J;
- $E_{chem} = 2454.35 + 42\,671.70 + 48.20 = 45\,174.25$ J (12.55 Wh). A componente dominante é a auxiliar.

Com SoC inicial de 72 %: $E_{rem} = 0.72 \times 2\,721\,600 - 45\,174.25 = 1\,914\,377.75$ J $= 70.34\,\% \ge 20\,\%$ → **"Continue / Complete Trip"**. Com 21 %: $E_{rem} = 571\,536 - 45\,174.25 = 526\,361.75$ J $= 19.34\,\% < 20\,\%$ → **"Return to Base Station"**.

## 5. Resultados

### 5.1 Potência e energia por metro (cargas 0–30 kg, 3 velocidades, 3 pisos)

![Energia por metro — robô standard.](../../output/usfa01/usfa01-energy-per-meter-standard.svg)

![Energia por metro — robô refrigerado ($P_{cold}$ = 28.2 W, USFA02).](../../output/usfa01/usfa01-energy-per-meter-refrigerated.svg)

![Potência elétrica — robô standard.](../../output/usfa01/usfa01-electrical-power-standard.svg)

A energia por metro diminui com a velocidade, porque o termo $(P_{aux} + P_{cold})/v$ é dominante: quanto mais depressa o robô anda, menos tempo os consumos fixos atuam por metro percorrido. O termo de tração $F_{rr}/\eta_m$ não depende da velocidade e cresce linearmente com a carga.

### 5.2 Viagens reais (USLP18)

Cada sub-encomenda foi decomposta em segmentos a partir de `export-route.csv`, com partida e regresso à estação do robô (`export-robots.csv`, `export-stations.csv`). Condições: $v = 1.0$ m/s, piso de vinil e carga igual à capacidade máxima do robô (25 kg), o que é conservativo, porque o ficheiro exportado não inclui a massa transportada. Nos robôs refrigerados, $P_{cold}$ é calculado pela USFA02 para cada viagem (duração real, metade do tempo em andamento sob a clarabóia, uma abertura de porta por loja e na entrega, 10 kg de produtos refrigerados, compressor).

| Sub-encomenda | Robô | d (m) | t_wait (s) | P_cold (W) | E_tração (J) | E_chem (Wh) | Dominante | SoC (%) | SoC mín. (%) | Ação |
|---|---|---|---|---|---|---|---|---|---|---|
| O00001-1 | R0007 (R) | 244 | 1800 | 41.6 | 3143 | 41.6 | Refrigeração (57 %) | 47 → 41.5 | 25.5 | Continue |
| O00001-2 | R0002 | 513 | 2400 | 0.0 | 5664 | 25.9 | Auxiliar (94 %) | 72 → 68.6 | 23.4 | Continue |
| O00002-1 | R0013 | 1031 | 2400 | 0.0 | 11374 | 31.8 | Auxiliar (90 %) | 78 → 73.8 | 24.2 | Continue |
| O00002-2 | R0002 | 594 | 2700 | 0.0 | 6550 | 29.3 | Auxiliar (94 %) | 72 → 68.1 | 23.9 | Continue |
| O00003-1 | R0019 | 374 | 2400 | 0.0 | 4126 | 24.3 | Auxiliar (95 %) | 91 → 87.8 | 23.2 | Continue |
| O00006-1 | R0007 (R) | 414 | 2100 | 35.2 | 5337 | 47.1 | Refrigeração (52 %) | 47 → 40.8 | 26.2 | Continue |
| O00006-2 | R0013 | 419 | 1800 | 0.0 | 4626 | 19.8 | Auxiliar (93 %) | 78 → 75.4 | 22.6 | Continue |
| O00006-3 | R0002 | 362 | 2400 | 0.0 | 3992 | 24.1 | Auxiliar (95 %) | 72 → 68.8 | 23.2 | Continue |
| O00008-1 | R0013 | 819 | 1200 | 0.0 | 9034 | 19.4 | Auxiliar (87 %) | 78 → 75.4 | 22.6 | Continue |
| O00009-1 | R0007 (R) | 237 | 2100 | 37.2 | 3056 | 44.6 | Refrigeração (54 %) | 47 → 41.1 | 25.9 | Continue |
| O00009-2 | R0013 | 292 | 1800 | 0.0 | 3220 | 18.3 | Auxiliar (95 %) | 78 → 75.6 | 22.4 | Continue |
| O00009-3 | R0029 | 403 | 1800 | 0.0 | 4442 | 19.6 | Auxiliar (94 %) | 82 → 79.4 | 22.6 | Continue |
| O00010-1 | R0007 (R) | 255 | 1800 | 41.4 | 3287 | 41.8 | Refrigeração (57 %) | 47 → 41.5 | 25.5 | Continue |
| O00010-2 | R0029 | 302 | 1800 | 0.0 | 3334 | 18.5 | Auxiliar (95 %) | 82 → 79.6 | 22.4 | Continue |
| O00010-3 | R0002 | 168 | 1800 | 0.0 | 1856 | 16.9 | Auxiliar (97 %) | 72 → 69.8 | 22.2 | Continue |

Legenda: (R) robô refrigerado; t_mov = d / v (v = 1.0 m/s); E_chem inclui as perdas de Joule; SoC = estado de carga à partida → no regresso.

![Energia por viagem e por componente.](../../output/usfa01/usfa01-trip-energy-breakdown.svg)

Todas as viagens são viáveis com os estados de carga exportados. A coluna "SoC mín." (no CSV `min_departure_soc_percent`) indica o estado de carga mínimo à partida abaixo do qual a ação seria **"Return to Base Station"**. O robô R0007 (47 %) é o que fica com menos folga.

O CSV `usfa01-step-energy-calibration.csv` exporta a energia por tipo de passo (deslocação por metro, paragem em loja, mudança de piso e paragem de entrega) para calibrar as penalizações de bateria da Robot Control App (Secção 5.2.6.3).

## 6. Discussão crítica

### 6.1 Ordem de grandeza: resistência do ar

$F_{drag} = \tfrac{1}{2}\rho\,C_d\,A\,v^2$ com $\rho = 1.2$ kg/m³, $C_d \approx 1.0$ (corpo paralelepipédico), $A \approx 0.4$ m² (≈ 0.5 m × 0.8 m) e $v = 1.5$ m/s dá $F_{drag} = 0.54$ N. A força de rolamento varia entre $F_{rr,min} = 0.010 \times 35 \times 9.81 = 3.43$ N e $F_{rr,max} = 22.07$ N, pelo que o arrasto representa 2.4 % a 15.7 % da força de rolamento. A potência de arrasto é $P_{drag} = 0.54 \times 1.5 = 0.81$ W, menos de 2.5 % de $P_{el}$ (≥ 32 W). O arrasto é pelo menos uma ordem de grandeza inferior às restantes parcelas e pode ser desprezado.

### 6.2 Componente que domina o consumo

Nas viagens reais, o robô está parado (em lojas, elevadores e na entrega) entre 70 % e 92 % do tempo. Nos robôs *standard*, a parcela auxiliar ($P_{aux}$ × duração total) representa cerca de 87 % a 97 % da energia. A tração fica entre 2 % e 13 % e as perdas de Joule ficam abaixo de 0.3 %. Nos robôs refrigerados, a refrigeração ($P_{cold}$ ≈ 35–42 W) passa a ser a maior parcela (≈ 52–57 %), seguida da auxiliar. **O consumo é dominado pelos consumos contínuos ao longo do tempo da missão, e não pela energia mecânica de tração.** Reduzir tempos de espera ou $P_{aux}$ tem mais impacto do que reduzir a massa ou a velocidade.

### 6.3 Limitações

- Os arranques e travagens frequentes ($\tfrac{1}{2}(m_r + m_c)v^2$ por arranque, ≈ 30–40 J) não são contabilizados, o que subestima ligeiramente a tração.
- O rendimento do motor diminui a cargas e velocidades baixas.
- A f.e.m. Li-ion varia entre ≈ 29.4 V (100 %) e ≈ 21 V (0 %), o que aumenta a corrente e as perdas no fim da descarga.
- Os percursos retilíneos subestimam a distância real em corredores. A massa real transportada não é exportada pela USLP18.
- Comparação com a USLP17: a USLP17 assume 8 h de autonomia (≈ 94 W médios). O modelo físico, com 30 W de base, prevê uma autonomia maior. A diferença deve-se aos valores propostos de $P_{aux}$ e da capacidade do *pack*.

# USFA02 — Balanço térmico do compartimento refrigerado

## 1. Modelo físico e hipóteses simplificadoras

- **Dimensões interiores compatíveis com 80 L:** $0.50 \times 0.40 \times 0.40\ \text{m} = 0.080\ \text{m}^3$, com área interior de referência $A = 2(0.5 \cdot 0.4 + 0.5 \cdot 0.4 + 0.4 \cdot 0.4) = 1.12\ \text{m}^2$.
- **Paredes como resistências térmicas em série** (convecção interior, condução no poliuretano, convecção exterior) em regime quase-estacionário. Despreza-se a resistência da chapa fina de revestimento.
- **Radiação solar sob a clarabóia** através da temperatura sol-ar $T_{sa}$. Nas viagens reais assume-se que metade do tempo em andamento é passado sob a clarabóia.
- **Abertura de porta:** em cada abertura (uma por loja visitada e uma na entrega) é renovada metade do ar interior, $V_{ar} = 0.040\ \text{m}^3$, que entra a $T_a = 22$ °C.
- **Arrefecimento dos produtos:** os produtos refrigerados são carregados no limite $T_{max} = 8$ °C (hipótese conservativa) e têm de ser levados a $T_i = 4$ °C, com calor específico $c_{prod} = 3500$ J/(kg·K) (alimentos refrigerados acima da congelação: laticínios, carne, peixe, 3.0–3.9 kJ/(kg·K)). Massa de referência por viagem: 10 kg.
- **Capacidade térmica efetiva** $C = \rho\,V\,c_p + m_{prod}\,c_{prod}$ (ar + produtos). A capacidade do forro interior é desprezada, o que dá um $\tau$ menor e é conservativo.
- **Falha de refrigeração:** resposta de 1.ª ordem com $\tau = R_{tot}\,C$ e temperatura uniforme no compartimento.

## 2. Parâmetros de referência (SI)

| Grandeza | Símbolo | Valor (SI) | Origem |
|---|---|---|---|
| Volume / área interior | $V;\ A$ | 0.080 m³; 1.12 m² | Definido (USLP08: 80 L) |
| Condutividade / espessura do poliuretano | $k;\ L$ | 0.025 W/(m·K); 0.03 m | Proposto |
| Convecção interior / exterior | $h_i;\ h_e$ | 5 / 10 W/(m²·K) | Proposto |
| Temperatura ambiente / interior / limite | $T_a;\ T_i;\ T_{max}$ | 22 / 4 / 8 °C | Proposto |
| Ar: massa volúmica / calor específico | $\rho;\ c_p$ | 1.2 kg/m³; 1005 J/(kg·K) | Constante |
| COP (Peltier / compressor) | COP | 0.5 / 2.0 | Proposto |
| Irradiância sob clarabóia / absortividade | $G;\ \alpha$ | 300 W/m²; 0.3 | Proposto |
| Ar renovado por abertura | $V_{ar}$ | 0.040 m³ (50 %) | Hipótese |
| Produtos: calor específico / temperatura de carga / massa | $c_{prod};\ T_{carga};\ m_{prod}$ | 3500 J/(kg·K); 8 °C; 10 kg | Hipótese justificada |

## 3. Dedução das expressões

### 3.1 Resistência térmica total e contribuição das camadas

$$R_{tot} = R_{conv,i} + R_{cond} + R_{conv,e} = \frac{1}{h_i A} + \frac{L}{k A} + \frac{1}{h_e A} \qquad [\text{K/W}]$$

A fração de cada camada é $R_j / R_{tot}$.

### 3.2 Condução pelas paredes e temperatura sol-ar

$$\dot Q_{walls} = \frac{T_{ext} - T_i}{R_{tot}} \qquad [\text{W}]$$

Sob a clarabóia, a energia solar absorvida ($\alpha G A$) equivale a uma subida fictícia da temperatura exterior:

$$T_{sa} = T_a + \frac{\alpha\,G}{h_e}, \qquad \dot Q_{walls,sky} = \frac{T_{sa} - T_i}{R_{tot}}$$

### 3.3 Portas, produtos e potência de refrigeração

$$Q_{opening} = \rho\,V_{ar}\,c_p\,(T_a - T_i), \qquad Q_{products} = m_{prod}\,c_{prod}\,(T_{carga} - T_i) \qquad [\text{J}]$$

$$Q_{total} = \sum_k \dot Q_{walls,k}\,\Delta t_k + N_{open}\,Q_{opening} + Q_{products}, \qquad \dot Q_{total} = \frac{Q_{total}}{\Delta t_{trip}}, \qquad P_{cold} = \frac{\dot Q_{total}}{\text{COP}} \qquad [\text{W}]$$

Este $P_{cold}$ é passado diretamente ao modelo energético da USFA01 (classe `RefrigeratedCompartment`).

### 3.4 Falha de refrigeração ("Hardware failure")

Com a refrigeração desligada em $t = 0$ e temperatura inicial $T_0$, o balanço $C\,\frac{dT}{dt} = \frac{T_a - T}{R_{tot}}$ tem solução:

$$T(t) = T_a - (T_a - T_0)\,e^{-t/\tau}, \qquad \tau = R_{tot}\,C, \qquad C = \rho\,V\,c_p + m_{prod}\,c_{prod}$$

Impondo $T(t_{max}) = T_{max}$:

$$t_{max} = -\tau\,\ln\!\left(\frac{T_a - T_{max}}{T_a - T_0}\right) \qquad [\text{s}]$$

Se $t_{max} \ge t_{rem}$ (tempo restante até à entrega), a ação é **"Continue"**; caso contrário, **"Call António"**.

### 3.5 Comparação com o componente Sensors (comando gth)

O componente Sensors responde ao comando `gth` com `{"hum":xx, "temp":xx}` e filtra os valores com uma mediana móvel de $n$ amostras (Secção 5.2.5). A classe `GthSensorComparator` aplica o mesmo filtro às leituras registadas após a falha, amostradas com período $\Delta t$. Para cada instante $t_k = k\,\Delta t$ calcula o desvio $e_k = T_{med}(t_k) - T(t_k)$ em relação ao modelo e o desvio máximo $\max|e_k|$:

- se as leituras ficam **acima** do modelo (aquecimento mais rápido), há uma carga não modelada (porta mal fechada, vedante danificado, produtos mais quentes) e a decisão deve usar a leitura real;
- se ficam **abaixo**, o modelo é conservativo (C real maior que o estimado).

## 4. Verificação manual dos casos de teste (TDD)

Os valores seguintes são os esperados em `Usfa02TddTest` e `Usfa02ProductsAndSensorsTddTest`.

**Caso 1 — Resistências** ($A = 1.12$ m²):

$$R_{conv,i} = \frac{1}{5 \times 1.12} = 0.178571\ \text{K/W}\ (13.33\,\%), \qquad R_{cond} = \frac{0.03}{0.025 \times 1.12} = 1.071429\ \text{K/W}\ (80.00\,\%)$$

$$R_{conv,e} = \frac{1}{10 \times 1.12} = 0.089286\ \text{K/W}\ (6.67\,\%), \qquad R_{tot} = 1.339286\ \text{K/W}$$

**Caso 2 — Sol-ar, paredes, porta e COP:**

$$T_{sa} = 22 + \frac{0.3 \times 300}{10} = 31\ ^\circ\text{C}, \qquad \dot Q_{walls} = \frac{22 - 4}{1.339286} = 13.44\ \text{W}, \qquad \dot Q_{walls,sky} = \frac{31 - 4}{1.339286} = 20.16\ \text{W}$$

$$Q_{opening} = 1.2 \times 0.040 \times 1005 \times (22 - 4) = 868.32\ \text{J}$$

Só para as paredes (13.44 W): $P_{cold,Peltier} = 13.44 / 0.5 = 26.88$ W; $P_{cold,comp} = 13.44 / 2.0 = 6.72$ W.

**Caso 3 — Tempo até $T_{max}$ com $C = 2000$ J/K** (valor de entrada do teste unitário): $\tau = 1.339286 \times 2000 = 2678.57$ s; $t_{max} = -2678.57 \times \ln(14/18) = 673.16$ s (11.2 min). Para $t_{rem} = 480$ s → "Continue"; para $t_{rem} = 1200$ s → "Call António". Este valor de $C$ corresponde a pouco mais de 0.5 kg de produtos. Os casos 4 e 5 usam a capacidade calculada a partir da massa de produtos.

**Caso 4 — Produtos e viagem de referência** (60 min, 50 % sob clarabóia, 3 aberturas, 10 kg de produtos):

$$Q_{products} = 10 \times 3500 \times (8 - 4) = 140\,000\ \text{J}$$

$$Q_{total} = 1800 \times 13.44 + 1800 \times 20.16 + 3 \times 868.32 + 140\,000 = 24\,192 + 36\,288 + 2604.96 + 140\,000 = 203\,084.96\ \text{J}$$

$$\dot Q_{total} = \frac{203\,084.96}{3600} = 56.4125\ \text{W}, \qquad P_{cold,comp} = \frac{56.4125}{2.0} = 28.2062\ \text{W}, \qquad P_{cold,Peltier} = \frac{56.4125}{0.5} = 112.8250\ \text{W}$$

**Caso 5 — Falha com produtos:**

$$C = 1.2 \times 0.080 \times 1005 + 10 \times 3500 = 96.48 + 35\,000 = 35\,096.48\ \text{J/K}$$

$$\tau = 1.339286 \times 35\,096.48 = 47\,004.21\ \text{s}, \qquad t_{max} = -47\,004.21 \times \ln\frac{14}{18} = 47\,004.21 \times 0.251314 = 11\,812.84\ \text{s}\ (3.28\ \text{h})$$

Com 1 kg: $C = 3596.48$ J/K, $\tau = 4816.71$ s, $t_{max} = 1210.51$ s. Para $t_{rem} = 1033.7$ s → "Continue"; para $t_{rem} = 1510.7$ s → "Call António".

**Caso 6 — Filtro e comparação gth.** A resposta `{"hum":45, "temp":5.5}` dá 5.5 °C. A mediana móvel ($n = 3$) de (4, 4, 30, 5, 5) é (4, 4, 4, 5, 5), ou seja, a leitura espúria de 30 °C é eliminada. Com $\tau = 10$ s e leituras (4, 16) °C de 10 em 10 s: em $t = 10$ s o modelo dá $T = 22 - 18\,e^{-1} = 15.3782$ °C, a mediana das leituras é 10 °C e o desvio é $-5.3782$ °C.

## 5. Resultados

### 5.1 Potência de refrigeração por cenário (viagem de 3600 s)

| Cenário | Carga térmica média (W) | P_cold Peltier (W) | P_cold compressor (W) |
|---|---|---|---|
| 1. Paredes (sombra) | 13.44 | 26.88 | 6.72 |
| 2. + 3 aberturas de porta | 14.16 | 28.33 | 7.08 |
| 3. + 50 % sob clarabóia | 17.52 | 35.05 | 8.76 |
| 4. + 10 kg de produtos (referência) | 56.41 | 112.83 | 28.21 |
| 5. 100 % sob clarabóia + portas + produtos | 59.77 | 119.55 | 29.89 |

![Potência elétrica de refrigeração por cenário.](../../output/usfa02/usfa02-cooling-power-comparison.svg)

### 5.2 Tempo até $T_{max}$ após falha, em função dos produtos transportados

| m_prod (kg) | C (J/K) | τ (s) | t_max (s) | t_max (min) | Ação se faltarem 30 min |
|---|---|---|---|---|---|
| 0 | 96.48 | 129.2 | 32.5 | 0.5 | Call António |
| 1 | 3596.48 | 4816.7 | 1210.5 | 20.2 | Call António |
| 5 | 17596.48 | 23566.7 | 5922.7 | 98.7 | Continue |
| 10 | 35096.48 | 47004.2 | 11812.8 | 196.9 | Continue |
| 25 | 87596.48 | 117316.7 | 29483.4 | 491.4 | Continue |

![Evolução da temperatura após falha.](../../output/usfa02/usfa02-failure-temperature-curve.svg)

### 5.3 Decisão "Continue" / "Call António" nas viagens refrigeradas reais

Pior caso: a falha ocorre à partida da estação e o tempo restante é o tempo até chegar ao local de entrega (deslocações a 1.0 m/s e esperas anteriores), calculado com os mesmos segmentos da USFA01.

| Sub-enc. | Robô | t até entrega (s) | m_prod (kg) | t_max (s) | Ação |
|---|---|---|---|---|---|
| O00001-1 | R0007 | 1034 | 1 | 1210 | Continue |
| O00001-1 | R0007 | 1034 | 10 | 11813 | Continue |
| O00001-1 | R0007 | 1034 | 25 | 29483 | Continue |
| O00006-1 | R0007 | 1511 | 1 | 1210 | **Call António** |
| O00006-1 | R0007 | 1511 | 10 | 11813 | Continue |
| O00006-1 | R0007 | 1511 | 25 | 29483 | Continue |
| O00009-1 | R0007 | 1405 | 1 | 1210 | **Call António** |
| O00009-1 | R0007 | 1405 | 10 | 11813 | Continue |
| O00009-1 | R0007 | 1405 | 25 | 29483 | Continue |
| O00010-1 | R0007 | 1455 | 1 | 1210 | **Call António** |
| O00010-1 | R0007 | 1455 | 10 | 11813 | Continue |
| O00010-1 | R0007 | 1455 | 25 | 29483 | Continue |

Com 10 kg ou mais de produtos refrigerados, a inércia térmica dos próprios produtos garante várias horas até 8 °C e o robô pode continuar. Com cargas muito pequenas (≈ 1 kg), o ar domina e $t_{max}$ ≈ 20 min, inferior ao tempo até à entrega em três das quatro viagens. Nesses casos deve ser chamado o António.

## 6. Discussão crítica

- **Isolamento.** O poliuretano representa 80 % de $R_{tot}$ (1.071 de 1.339 K/W). O desempenho depende sobretudo da integridade e da espessura do isolamento.
- **Carga dominante.** Na viagem de referência, o arrefecimento dos produtos (140 kJ) representa 69 % da energia térmica total. As paredes representam 30 % e as aberturas de porta apenas 1.3 %. É por isso que $P_{cold}$ sobe de ≈ 9 W (só paredes, portas e clarabóia) para ≈ 28 W com produtos.
- **Escolha tecnológica.** Para a mesma carga térmica, o compressor (COP 2.0) consome 4 vezes menos do que a célula Peltier (COP 0.5): 28.2 W contra 112.8 W na viagem de referência. Com Peltier, a refrigeração passaria a consumir mais do que a tração e a eletrónica juntas e reduziria a autonomia de forma significativa. **O compressor é a tecnologia adequada.** A Peltier só se justificaria para cargas muito pequenas, pelo menor volume, massa e ruído.
- **Comparação com o componente Sensors (gth).** A comparação está implementada (`GthSensorComparator`, testada no Caso 6) e é executada pelo `Usfa02Main` sobre o registo `data/gth/gth-readings.txt` (uma resposta gth por linha, período de 10 s, mediana de 5 amostras), produzindo `output/usfa02/usfa02-gth-vs-model.csv`. **Nesta versão ainda não foi incluído o registo de leituras do Raspberry Pi Pico**, pelo que a comparação numérica com o modelo fica por apresentar.
- **Limitações.** O modelo assume temperatura uniforme (sem estratificação) e equilíbrio instantâneo entre o ar e os produtos, e ignora as pontes térmicas nas dobradiças e vedantes. O $c_{prod}$ e a temperatura de carga são hipóteses: produtos carregados abaixo de 8 °C reduzem $Q_{products}$ e $P_{cold}$.

# USFA03 — Travagem e deteção de obstáculos em função da carga

## 1. Modelo físico e hipóteses simplificadoras

- **Desaceleração constante:** durante o tempo de reação $t_r = 0.3$ s o robô mantém a velocidade $v$; depois trava com desaceleração constante $a$ até parar.
- **Piso horizontal:** a desaceleração é limitada pelo menor de dois valores, a capacidade de travagem dos motores $F_b/(m_r + m_c)$ e a aderência pneu-piso $\mu_s g$.
- **Carga como corpo rígido:** não desliza enquanto a força de inércia não exceder o atrito estático produto-caixa, com $\mu_{box} = 0.40$ (embalagens de cartão ou plástico sobre um fundo polimérico ou metálico, gama típica 0.3–0.5).
- **Ótica:** frações refletida e transmitida em incidência normal pelas equações de Fresnel, complementadas pela lei de Snell para incidência oblíqua.
- **Alcance de deteção e margem:**
    - alcance efetivo $d_{det} = 3$ m: valor conservador, muito abaixo do alcance nominal de um LiDAR 2D de 905 nm, para cobrir alvos de baixa refletividade (roupa escura), vidro ($R \approx 8\,\%$) e oclusões por pessoas num corredor movimentado;
    - margem de segurança $d_{margin} = 1$ m: ≈ 0.5 m de folga mínima até à pessoa, mais ≈ 0.4 m que um peão a 1.4 m/s percorre na direção do robô durante $t_r$, arredondado.

## 2. Parâmetros de referência (SI)

| Grandeza | Símbolo | Valor (SI) | Origem |
|---|---|---|---|
| Massa do robô (standard / refrigerado) | $m_r$ | 35 / 45 kg | Proposto |
| Massa da carga | $m_c$ | 0 a 30 kg (frota: máx. 25 kg) | USLP08 / USLP18 |
| Velocidades | $v$ | 0.5; 1.0; 1.5 m/s | Proposto |
| Atrito estático pneu-piso (seco / molhado) | $\mu_s$ | 0.6 / 0.3 | Proposto |
| Tempo de reação | $t_r$ | 0.3 s | Proposto |
| Força máxima de travagem | $F_b$ | 60 N | Proposto |
| Comprimento de onda do LiDAR | $\lambda$ | 905 nm | Proposto |
| Índices de refração (ar / vidro) | $n_1;\ n_2$ | 1.0; 1.5 | Proposto |
| Velocidade da luz / constante de Planck | $c;\ h$ | 3.00×10⁸ m/s; 6.62607×10⁻³⁴ J·s | Constantes |
| Atrito estático produto-caixa | $\mu_{box}$ | 0.40 | Hipótese justificada |
| Alcance efetivo de deteção / margem | $d_{det};\ d_{margin}$ | 3 m; 1 m | Hipótese justificada |

## 3. Dedução das expressões

### 3.1 Desaceleração, distâncias e tempo de paragem

$$a = \min\!\left(\frac{F_b}{m_r + m_c},\ \mu_s\,g\right) \qquad [\text{m/s}^2]$$

Durante $t_r$: $d_{react} = v\,t_r$. Na travagem, de $v_f^2 = v^2 - 2\,a\,d_{brake}$ com $v_f = 0$:

$$d_{brake} = \frac{v^2}{2a}, \qquad d_{stop} = v\,t_r + \frac{v^2}{2a}\ [\text{m}], \qquad t_{stop} = t_r + \frac{v}{a}\ [\text{s}]$$

### 3.2 Deslizamento da carga

No referencial do robô em desaceleração, a força de inércia sobre a carga é $m_c\,a$. Não há deslizamento se $m_c\,a \le \mu_{box}\,m_c\,g$, isto é:

$$a \le \mu_{box}\,g$$

### 3.3 LiDAR (905 nm) e vidro

$$f = \frac{c}{\lambda}, \qquad E_{fotão} = h\,f = \frac{h\,c}{\lambda}, \qquad d = \frac{c\,\Delta t}{2} \;\Rightarrow\; \Delta t_{min} = \frac{2\,\Delta d}{c}$$

$$n_1 \sin\theta_1 = n_2 \sin\theta_2, \qquad R_0 = \left(\frac{n_1 - n_2}{n_1 + n_2}\right)^2, \qquad T_0 = 1 - R_0$$

Uma montra ou guarda de vidro tem **duas** interfaces (ar-vidro e vidro-ar). Sem absorção e somando as reflexões múltiplas incoerentes:

$$R_{placa} = \frac{2R_0}{1 + R_0}, \qquad T_{placa} = 1 - R_{placa}$$

### 3.4 Velocidade máxima segura

A distância de paragem não pode exceder a distância disponível $D = d_{det} - d_{margin}$:

$$v\,t_r + \frac{v^2}{2a} = D \iff \frac{1}{2a}\,v^2 + t_r\,v - D = 0 \;\Longrightarrow\; v_{safe} = a\left(-t_r + \sqrt{t_r^2 + \frac{2D}{a}}\right) \qquad [\text{m/s}]$$

## 4. Verificação manual dos casos de teste (TDD)

Os valores seguintes são os esperados em `Usfa03TddTest` e `Usfa03SafeSpeedAndOpticsTddTest`.

**Caso 1 — Standard, sem carga, piso seco** ($m_r = 35$ kg, $v = 1.0$ m/s):

$$\frac{F_b}{m_r + m_c} = \frac{60}{35} = 1.714286\ \text{m/s}^2, \qquad \mu_s g = 0.6 \times 9.81 = 5.886\ \text{m/s}^2 \Rightarrow a = 1.714286\ \text{m/s}^2\ \text{(motores)}$$

$$d_{react} = 0.300\ \text{m}, \quad d_{brake} = \frac{1.0^2}{2 \times 1.714286} = 0.291667\ \text{m}, \quad d_{stop} = 0.591667\ \text{m}, \quad t_{stop} = 0.3 + \frac{1.0}{1.714286} = 0.883333\ \text{s}$$

**Caso 2 — Carga máxima, piso molhado** ($m_r + m_c = 65$ kg, $v = 1.5$ m/s):

$$\frac{60}{65} = 0.923077\ \text{m/s}^2 < 0.3 \times 9.81 = 2.943\ \text{m/s}^2 \Rightarrow a = 0.923077\ \text{m/s}^2\ \text{(motores)}$$

$$d_{react} = 0.450\ \text{m}, \quad d_{brake} = \frac{1.5^2}{2 \times 0.923077} = 1.21875\ \text{m}, \quad d_{stop} = 1.66875\ \text{m}, \quad t_{stop} = 0.3 + \frac{1.5}{0.923077} = 1.925\ \text{s}$$

**Caso 3 — Deslizamento, fotão e vidro em incidência normal.** $a_{slide,max} = 0.40 \times 9.81 = 3.924$ m/s². Como $a \le 1.714 < 3.924$ m/s², a carga nunca desliza.

$$f = \frac{3.00 \times 10^8}{905 \times 10^{-9}} = 3.3149 \times 10^{14}\ \text{Hz}, \qquad E = \frac{6.62607 \times 10^{-34} \times 3.00 \times 10^8}{905 \times 10^{-9}} = 2.1965 \times 10^{-19}\ \text{J}\ (1.371\ \text{eV})$$

$$\Delta t_{min} = \frac{2 \times 0.01}{3.00 \times 10^8} = 6.667 \times 10^{-11}\ \text{s} = 66.7\ \text{ps}, \qquad R_0 = \left(\frac{1.0 - 1.5}{1.0 + 1.5}\right)^2 = 0.04, \qquad T_0 = 0.96$$

**Caso 4 — Velocidade máxima segura** ($D = 3 - 1 = 2$ m):

$$\text{standard, vazio: } v_{safe} = 1.714286\left(-0.3 + \sqrt{0.09 + \frac{2 \times 2}{1.714286}}\right) = 1.714286\,(-0.3 + 1.556706) = 2.1544\ \text{m/s}$$

$$\text{refrigerado, 25 kg, molhado: } a = \frac{60}{70} = 0.857143,\quad v_{safe} = 0.857143\left(-0.3 + \sqrt{0.09 + 4.666667}\right) = 0.857143\,(1.880979) = 1.6123\ \text{m/s}$$

Se $d_{margin} \ge d_{det}$, então $v_{safe} = 0$.

**Caso 5 — Tempo de voo e Snell.** Para $\Delta t = 2 \times 10 / (3 \times 10^8) = 66.67$ ns, $d = c\,\Delta t / 2 = 10$ m. Ar → vidro a 30°: $\sin\theta_2 = \frac{1.0}{1.5}\sin 30^\circ = 0.3333$, logo $\theta_2 = 19.47^\circ$ (0.339837 rad). Vidro → ar a 60°: $1.5 \sin 60^\circ = 1.299 > 1$, há reflexão interna total; o ângulo crítico é $\arcsin(1/1.5) = 41.8^\circ$.

**Caso 6 — Placa de vidro:** $R_{placa} = \dfrac{2 \times 0.04}{1 + 0.04} = 0.0769$ (7.7 %), $T_{placa} = 0.9231$ (92.3 %).

## 5. Resultados

![Distância de paragem — robô standard.](../../output/usfa03/usfa03-stopping-distance-standard.svg)

![Distância de paragem — robô refrigerado.](../../output/usfa03/usfa03-stopping-distance-refrigerated.svg)

![Limites de desaceleração: motores, aderência e deslizamento da carga.](../../output/usfa03/usfa03-deceleration-limits.svg)

### Velocidade máxima segura de cada robô da frota (USLP18, `export-robots.csv`)

| Robô | Refrigerado | m_r (kg) | m_c (kg) | a (m/s²) | Limitado por | v_safe (m/s) | v de operação (m/s) |
|---|---|---|---|---|---|---|---|
| R0002 | Não | 35 | 0 | 1.7143 | motores | 2.154 | 1.50 |
| R0002 | Não | 35 | 25 | 1.0000 | motores | 1.722 | 1.50 |
| R0007 | Sim | 45 | 0 | 1.3333 | motores | 1.944 | 1.50 |
| R0007 | Sim | 45 | 25 | 0.8571 | motores | 1.612 | 1.50 |
| R0013 | Não | 35 | 0 | 1.7143 | motores | 2.154 | 1.50 |
| R0013 | Não | 35 | 25 | 1.0000 | motores | 1.722 | 1.50 |
| R0019 | Não | 35 | 0 | 1.7143 | motores | 2.154 | 1.50 |
| R0019 | Não | 35 | 25 | 1.0000 | motores | 1.722 | 1.50 |
| R0029 | Não | 35 | 0 | 1.7143 | motores | 2.154 | 1.50 |
| R0029 | Não | 35 | 25 | 1.0000 | motores | 1.722 | 1.50 |

Como a travagem é sempre limitada pelos motores, os resultados em piso seco e molhado coincidem e a tabela mostra uma linha por condição de carga. O CSV `usfa03-fleet-max-safe-speed.csv` contém as duas superfícies.

## 6. Discussão crítica

- **Motores vs. aderência.** Com $F_b = 60$ N e massas entre 35 e 75 kg, a desaceleração dos motores fica entre 0.80 e 1.71 m/s², sempre abaixo da aderência (2.94 m/s² em piso molhado e 5.89 m/s² em piso seco). A travagem é limitada pelos motores. **A carga aumenta a distância de paragem** porque reduz a desaceleração disponível ($a = F_b/(m_r + m_c)$) e aumenta a energia cinética a dissipar com a mesma força de travagem.
- **Velocidade segura vs. velocidade de operação.** Todos os $v_{safe}$ (1.61–2.15 m/s) ficam acima da velocidade máxima estudada (1.5 m/s), pelo que, com 3 m de alcance efetivo e 1 m de margem, **qualquer robô da frota pode circular até 1.5 m/s**, com folga entre 7 % (refrigerado carregado) e 44 % (standard vazio). A USLP17 usa 3 km/h (0.83 m/s), muito abaixo destes limites. Se o alcance efetivo descer para 2 m (por exemplo, em alvos escuros), $D = 1$ m e $v_{safe}$ cai para ≈ 1.1–1.4 m/s, abaixo de 1.5 m/s. Por isso, o alcance efetivo deve ser validado experimentalmente.
- **Deteção do vidro.** Mesmo considerando as duas faces, apenas ≈ 7.7 % da radiação é refletida, e só em incidência quase normal. A reflexão é especular: com incidência oblíqua, a fração refletida aumenta, mas é desviada para longe do sensor. Mais de 92 % atravessa o vidro. **Montras e guardas de vidro limpo não são detetadas de forma fiável pelo LiDAR de 905 nm**: é necessária fusão com sensores ultrassónicos ou marcação das superfícies de vidro no mapa, com margens adicionais.
- **Limitações.** O modelo ignora a transferência de carga entre eixos durante a travagem, a variação da refletância com o ângulo e a polarização, e a refletividade difusa de caixilharias e películas. Assume também uma força de travagem constante e independente da velocidade.
