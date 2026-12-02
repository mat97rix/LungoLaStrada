# Point of Interest

App Android che lavora accanto a Google Maps. Mentre navighi, ti avvisa con una notifica a schermo quando passi vicino a un punto di interesse (chiese, monumenti, musei, castelli, parchi...). La notifica contiene una breve spiegazione presa da Wikipedia e il pulsante **Vai**, che apre Google Maps verso quel punto.

## Come provarla

1. Installa **Android Studio** (gratuito): https://developer.android.com/studio
2. *File → Open* e scegli la cartella `LungoLaStrada`. Al primo avvio Android Studio scarica da solo quello che serve.
3. Collega il telefono con il cavo USB (con *Debug USB* attivo nelle Opzioni sviluppatore) e premi ▶ **Run**.
4. Nell'app concedi i permessi elencati nella sezione 1:
   - **Posizione** e poi **Consenti sempre**, per seguirti anche quando Maps è in primo piano;
   - **Notifiche**;
   - **Accesso alle notifiche**, che serve solo a capire quando Google Maps sta navigando;
   - **Nessuna limitazione batteria**, altrimenti Android potrebbe bloccare l'avvio automatico.
5. Avvia una navigazione in Google Maps: l'app parte da sola, e lo vedi dalla notifica "Lungo la strada è attivo". Quando la navigazione finisce, si ferma da sola.

## Novità della versione 1.5

- **Nuova mappa** (MapLibre + OpenFreeMap): punti blu per i posti visti, ambra per quelli salvati, la tua posizione, filtri Tutti/Visti/Salvati e schede in basso con "Portami" e "Leggi".
- **Da passeggero**: la modalità "Sono passeggero", attivabile dall'app o dalla notifica, rimette i pulsanti anche in auto, solo per quel viaggio.
- **Avvio quando sei su un veicolo**: l'app parte da sola in auto, pullman o treno, anche senza Bluetooth e anche da passeggero.

## Novità della versione 1.4

- **Introduzione al primo avvio** e [informativa sulla privacy](PRIVACY.md), con i crediti di Wikipedia e OpenStreetMap.
- **La voce non disturba**: aspetta che finiscano le indicazioni del navigatore e le telefonate.
- **Testi più puliti**: niente parentesi con date e pronunce, niente doppioni (chiesa e campanile), precedenza ai posti più importanti invece che al più vicino.
- **"Di più"**: un pulsante nella notifica fa ascoltare la descrizione completa.
- **Bussola a piedi**: "alla tua sinistra" anche quando sei fermo e guardi intorno.
- **Mappa** dei posti visti e salvati (OpenStreetMap).
- **Diario del giorno** da condividere come immagine.
- **Offline**: puoi scaricare i posti nel raggio di 10 km.
- **Rapporto errori**: se l'app si chiude, al riavvio puoi inviare il rapporto. Nulla viene inviato da solo.
- **Firma privata**: se nei segreti del repository ci sono `POI_KEYSTORE_B64`, `POI_KEYSTORE_PASSWORD` e `POI_KEY_ALIAS`, l'APK viene firmato con la chiave privata.

## Novità della versione 1.3

- **A piedi, in bici, in auto**: l'app capisce dalla velocità come ti muovi e cambia raggio, posti segnalati e frequenza degli avvisi. Puoi anche scegliere la modalità a mano.
- **Direzione**: "alla tua sinistra, a 80 metri…". In bici e in auto i posti già superati non vengono annunciati.
- **In auto solo voce**: niente pulsanti nella notifica. Ogni posto finisce in **Visti di recente**, da riprendere quando ti fermi.
- **Avvio automatico senza accesso alle notifiche**: quando il telefono si collega al **Bluetooth dell'auto**, oppure con il **riquadro nelle impostazioni rapide** o la scorciatoia sull'icona. L'avvio con Google Maps resta come opzione avanzata.

## Novità della versione 1.2

- Nuovo nome e nuova icona: **Point of Interest**.
- Interfaccia ridisegnata: pulsante grande Avvia/Ferma, configurazione guidata che sparisce quando è completa, impostazioni divise in schede.
- Voce migliorata: puoi scegliere il **timbro** tra le voci installate (le "molto naturali" vengono proposte per prime) e la **velocità**, e ascoltare un esempio.

## Novità della versione 1.1

- **Voce**: legge ad alta voce il nome del posto e due frasi di spiegazione. Intanto abbassa la voce di Maps e la musica.
- **Pulsanti nella notifica**: Vai, Ascolta, Salva. Toccando la notifica si apre la voce di Wikipedia.
- **Foto** del luogo nella notifica.
- **Categorie**: puoi scegliere cosa segnalare (chiese, castelli, musei, natura, monumenti, altro).
- **Luoghi salvati**: un elenco nell'app, con i pulsanti "Portami" e "Leggi".

## Come funziona

| File | Ruolo |
|---|---|
| `MapsNavListener.kt` | Vede la notifica fissa di navigazione di Google Maps e avvia o ferma il servizio |
| `PoiService.kt` | Segue il GPS, cerca i punti vicini ogni circa 150 m o 60 s e mostra la notifica |
| `WikiRepo.kt` | Interroga Wikipedia (gratis, senza chiave): trova le voci geolocalizzate vicine e ne prende le prime 3 frasi |
| `MainActivity.kt` | Gestisce permessi, raggio (100–2000 m), lingua e avvio manuale |

Regole contro lo spam: ogni punto viene segnalato una sola volta per viaggio, passano almeno 45 secondi tra due avvisi e vengono scartate strade, stazioni, comuni e quartieri.

## Limiti da conoscere

- **"Vai" sostituisce la destinazione in Maps.** Google non permette ad altre app di aggiungere una tappa a una navigazione già in corso. Dopo la visita riprendi la destinazione dalle ricerche recenti di Maps.
- Il filtro dei punti "interessanti" si basa su parole chiave. Puoi modificarlo in `WikiRepo.kt`, nelle liste `skipTitlePrefixes` e `skipDescriptionWords`.
- Funziona solo su Android, dalla versione 8 in su. Su iPhone non è possibile leggere lo stato di Google Maps.
- Alcuni produttori, come Xiaomi, Huawei e Samsung, hanno risparmi energetici aggressivi. Se l'app non parte da sola, cerca "avvio automatico" o "app in background" nelle impostazioni del telefono.

## Idee per migliorarla

- Usare Google Places API al posto di Wikipedia, per foto, orari e valutazioni (serve una chiave a pagamento).
- Aggiungere un pulsante "Ricordamelo", che salva il punto in una lista da visitare più tardi.
- Filtrare per categoria (solo chiese, solo natura, solo musei...).
