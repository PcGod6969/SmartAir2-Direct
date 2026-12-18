# SmartAir2 Direct

**Lokalne sterowanie klimatyzatorami Haier SmartAir2 przez oryginalny moduł Wi-Fi KZW-W002.**
Bez płytki ESP, bez lutowania i bez chmury. Aplikacja na Androida i integracja Home Assistant
łączą się bezpośrednio z firmowym modułem Haier w Twojej sieci domowej.

[English → README.md](README.md)

<p>
  <img src="docs/screenshots/main.png" width="260" alt="Ekran główny">
  <img src="docs/screenshots/controls.png" width="260" alt="Temperatura, wentylator, żaluzje">
  <img src="docs/screenshots/history.png" width="260" alt="Historia pracy">
</p>

## Zawartość

| | |
|---|---|
| `android/` | aplikacja **SmartAir2 Direct** (na polskim telefonie nazywa się „Klima”), Android 8.0+, PL i EN |
| `custom_components/haier_kzw/` | integracja Home Assistant (encja `climate`, lokalny odczyt) |
| `docs/PROTOCOL.md` | opis lokalnego protokołu modułu, bajt po bajcie (po angielsku) |
| `tools/smartair2_status.py` | odczyt stanu z wiersza poleceń, bez wysyłania poleceń |

## Najpierw: sparuj moduł w aplikacji Haier

> [!IMPORTANT]
> Ten projekt **nie** podłącza modułu do Wi-Fi. KZW-W002 poznaje Twoją sieć tylko przez
> parowanie w aplikacji producenta, więc **najpierw sparuj go w oficjalnej aplikacji Haier
> smartAir2.** Dopiero wtedy ta aplikacja i Home Assistant mogą go znaleźć.

1. Włóż moduł KZW-W002 do gniazda modułu Wi-Fi w klimatyzatorze (miejsce opisuje instrukcja klimy).
2. Zainstaluj oficjalną aplikację **Haier smartAir2**. Nazwa w sklepie może się różnić w zależności od kraju.
3. Dodaj w niej klimatyzator i przejdź parowanie Wi-Fi. Użyj sieci **2,4 GHz**, bo moduł nie obsługuje 5 GHz.
4. Sprawdź, czy aplikacja Haier włącza i wyłącza klimę. To potwierdza, że moduł jest w Twojej sieci.
5. W routerze przypisz modułowi **stały adres IP** (rezerwacja DHCP).

Od tej chwili aplikacja i integracja rozmawiają z modułem bezpośrednio w sieci lokalnej.

## Aplikacja na Androida

**Instalacja**: pobierz APK ze strony [Releases](../../releases) i otwórz go na telefonie
albo zbuduj aplikację samodzielnie (instrukcja w README po angielsku).

**Pierwsze uruchomienie**: aplikacja przeszukuje sieć Wi-Fi w poszukiwaniu modułu (TCP 56800)
i zapisuje jego adres. Jeśli go nie znajdzie, otwiera ustawienia. Tam można wpisać adres ręcznie
albo ponownie nacisnąć **Szukaj w sieci**. Telefon musi być w tej samej sieci Wi-Fi co moduł.

**Funkcje**

* włączanie i wyłączanie oraz przycisk **Tylko wentylacja**
* tryby: auto, chłodzenie, grzanie, osuszanie, wentylacja
* temperatura 16–30 °C, wentylator auto / niski / średni / wysoki
* żaluzje: wył., ruch góra–dół, ustawienie maksymalnie w dół
* **timer wyłączenia**: gotowe czasy albo dowolna liczba minut. Działa przy zamkniętej
  aplikacji i po restarcie telefonu.
* **historia pracy** z 24 godzin, 30 dni i 12 miesięcy w podziale na tryby. Telefon liczy ją
  sam, bez serwera i bez Home Assistant: usługa w tle co minutę odczytuje tryb klimy, gdy
  telefon jest w sieci domowej.
* język polski i angielski, zgodnie z językiem telefonu. Na Androidzie 13+ język można też
  wybrać osobno dla aplikacji w ustawieniach systemu.

Ustawienia połączenia otwiera dotknięcie linii stanu pod tytułem.

## Home Assistant

Skopiuj `custom_components/haier_kzw` do katalogu konfiguracji HA, tak aby powstał
`<config>/custom_components/haier_kzw/`, i zrestartuj Home Assistant. Można też dodać to
repozytorium w HACS jako repozytorium niestandardowe (kategoria *Integration*).

Następnie wejdź w **Ustawienia → Urządzenia i usługi → Dodaj integrację**, wybierz
**Haier SmartAir2 (KZW-W002, local)** i podaj adres IP modułu.

Integracja tworzy jedną encję `climate`: tryby, temperatura, wentylator, żaluzje
(`off`, `vertical`, `max_down`) oraz włączanie i wyłączanie. Stan jest odczytywany co 30 s
i od razu po każdym poleceniu.

## Ograniczenia

* Projekt sprawdzono na **jednym** klimatyzatorze Haier SmartAir2 z modułem KZW-W002. Inne
  modele SmartAir2 prawdopodobnie działają, ale bajty mogą się różnić.
* **Ruchu lewo–prawo** nie udało się włączyć przez moduł, więc nie ma go w aplikacji.
* Lokalny protokół modułu **nie ma uwierzytelniania**: każdy w tej samej sieci może sterować
  klimą. Trzymaj moduł w zaufanej sieci, np. w osobnej sieci dla urządzeń IoT.
* Moduł obsługuje jedno połączenie naraz. Aplikacja i HA łączą się krótko, więc mogą działać
  równocześnie, ale polecenie wysłane w tej samej chwili co odczyt drugiego klienta może
  wymagać powtórzenia.

## Zastrzeżenie

To niezależny projekt, niezwiązany z firmą Haier ani przez nią nie wspierany. Nazwy
„Haier” i „smartAir2” należą do ich właścicieli i służą tu wyłącznie do opisu zgodnego
sprzętu. Używasz na własną odpowiedzialność.

## Licencja

[MIT](LICENSE) © 2026 VGsofthome
