# Changelog

Storia delle versioni di SMBCommander, la più recente in alto. Le versioni fino alla 1.19.0 sono descritte nelle
[release su GitHub](https://github.com/thamichele/SMBCommander/releases).

## 1.34.2 — 2027-01-02
- Corretto: su Debian e Ubuntu il componente che apre le foto HEIC dei telefoni si installa sempre insieme all'app,
  anche dove i pacchetti consigliati sono disattivati

**App per PC Linux**
- Corretto: chiudendo una foto o un video a schermo intero la finestra torna com'era, anche se era massimizzata
- Modificato: a schermo intero c'è la X in alto a destra, e il cestino è la prima delle icone, lontano dalla X
- Corretto: annullando «Incolla» quando i nomi ci sono già, i file tagliati non si perdono più dagli appunti
- Corretto: i risultati di una ricerca nelle sottocartelle non spariscono quando finisce un trasferimento
- Corretto: chiudendo l'app durante un caricamento, il file provvisorio viene tolto dal NAS
- Corretto: un'immagine troppo grande o un'anteprima rovinata non fanno più chiudere l'app
- Corretto: un file cambiato sul NAS non mostra più la miniatura di prima
- Corretto: «Dimentica NAS» cancella anche i file aperti dagli archivi ZIP
- Corretto: posizione di colonne, campo di ricerca, lettore musicale nelle finestre piccole, foto ingrandita che usciva
  dallo schermo e menu del tasto destro con il tema scuro

**App Android**
- Corretto: nella pulizia rapida una foto che non si riesce a scartare torna in coda e non viene contata
- Corretto: uno scaricamento interrotto non lascia più sul telefono un file incompleto
- Corretto: il backup salva anche le foto di cui Android dichiara una dimensione sbagliata
- Corretto: con molte cartelle si possono scorrere le finestre «Aggiungi una cartella» e «Dove salvare le foto»

## 1.34.1 — 2027-01-02
- Aggiunto: l'app per PC Linux mostra la sua versione in basso a sinistra
- L'app Android non cambia

## 1.34.0 — 2027-01-02
**Lettori integrati nell'app per PC Linux**, come su Android
- Aggiunto: i video si guardano dentro l'app, letti dal NAS senza scaricarli, con schermo intero, formato e volume
- Aggiunto: le foto si aprono dentro l'app, con zoom e passaggio alla successiva, comprese quelle HEIC dei telefoni
- Aggiunto: la musica suona dentro l'app, con copertina e coda dei brani della cartella, mentre si sfogliano i file
- Aggiunto: gli archivi ZIP si aprono come cartelle, e si possono estrarre sul NAS
- Aggiunto: «Apri con app di sistema» nel menu del tasto destro
- I pacchetti installano anche le librerie mpv e libheif
- L'app Android non cambia

## 1.33.0 — 2027-01-02
- Aggiunto: vista a blocchi nell'app per PC Linux, con le miniature di foto e video. Per i video serve la libreria mpv,
  che i pacchetti installano da soli
- Aggiunto: vista a blocchi anche nella schermata iniziale di Android («Le mie cartelle»)
- Aggiunto: nella vista a blocchi le cartelle mostrano le foto e i video che contengono, come in Windows. Se dentro ci
  sono solo altre cartelle, l'anteprima viene da quelle
- Modificato: l'anteprima animata dei video passa da tre a dieci fotogrammi, dall'inizio alla fine del video, uno al
  secondo. I video sotto i 7 secondi circa ne mostrano di meno
- Modificato: le anteprime animate già in cache si rifanno, una volta sola

## 1.32.1 — 2027-01-02
**SMBCommander per PC Linux** (la 1.32.0 è stata solo un pacchetto di prova)
- Aggiunto: l'app per PC, con pacchetti per Arch Linux e per Debian e Ubuntu in ogni release
- Aggiunto: repository per pacman e per apt, così l'app per PC si aggiorna insieme al sistema
- Aggiunto: sul PC, come su Android, si vedono e si caricano solo le cartelle del NAS che aggiungi
- Aggiunto: sul PC si sfogliano le cartelle del NAS, si caricano (anche trascinandoli) e si scaricano file e cartelle,
  si copia, sposta, rinomina, si usa il cestino e si cerca anche nelle sottocartelle
- Aggiunto: un file aperto dal PC con il suo programma torna sul NAS a ogni salvataggio, senza mai sovrascrivere le
  modifiche fatte da altri
- L'app Android non cambia

## 1.31.3 — 2026-12-31
Release di sicurezza, stabilità e velocità: l'aspetto dell'app non cambia.

**Ordinamento**
- Corretto: l'ordinamento per nome confronta i numeri per valore. Il 10 viene dopo il 9 e non dopo l'1, e gli zeri
  davanti non contano: 1, 01 e 001 valgono uguale e stanno vicini. Vale per l'elenco dei file, gli archivi, le
  condivisioni del NAS, le cartelle di «Salva sul NAS» e gli album

**Sicurezza**
- La password scritta nelle schermate dei NAS non viene più conservata nello stato temporaneo dell'app. Ruotando il
  telefono mentre la si scrive va riscritta
- Cambiare la data del telefono non evita più lo sblocco dell'app. Dopo un riavvio del telefono, e una volta dopo
  questo aggiornamento, lo sblocco viene chiesto di nuovo
- Il selettore file di Android non mostra più il cestino della Pulizia rapida

**File che non si perdono più**
- Spostando una cartella fra due condivisioni, i file aggiunti o modificati durante la copia non vengono eliminati
- «Tieni entrambi», «Salva sul NAS» e il backup non sovrascrivono un file comparso con lo stesso nome nel frattempo
- Un file messo nel cestino non va perso se la connessione cade in quel momento
- Una cartella che riceve un file proprio mentre viene tolta perché vuota non viene eliminata
- Le modifiche salvate da altre app arrivano sul NAS anche se SMBCommander viene chiusa prima dell'invio
- Pulizia rapida: svuotando il cestino non si perde una foto scartata nello stesso momento da un altro telefono; una
  foto che non si riesce a leggere resta al suo posto; le scelte non ancora salvate non si perdono ricaricando

**Connessione e trasferimenti**
- Annullare un'operazione non interrompe più le altre in corso sul NAS
- Rinomina, eliminazione e nuova cartella non risultano più fallite quando si è persa solo la risposta del NAS
- Un NAS aggiunto non sparisce più se la sua password per un momento non si può leggere
- Dimenticare o togliere un NAS non blocca più l'app
- Pausa e annulla non lasciano file temporanei nascosti sul NAS
- Alcuni archivi ZIP mostravano cartelle che non si aprivano; quelli danneggiati danno un errore chiaro

**Backup foto**
- Una foto che non supera la verifica non blocca più il backup delle altre
- Le foto eliminate apposta non vengono più ricaricate se il loro elenco non si legge, e le eliminazioni fatte insieme
  da galleria e Pulizia rapida restano tutte nell'elenco
- Il backup si ferma subito quando lo chiede Android, e il suo registro regge a uno spegnimento durante la scrittura
- «Libera spazio» chiuso durante il controllo non ricompare da solo

**Miniature, musica e schermate**
- Copertine, PDF e anteprime animate non restano più senza immagine dopo un errore di rete temporaneo; due brani con
  lo stesso titolo non condividono più la copertina
- Con la memoria del telefono piena non restano miniature incomplete, e le anteprime animate non chiudono l'app
- La preparazione delle miniature in sottofondo non può più bloccarsi quando la galleria cambia
- Cestino vuoto fermo sul caricamento, «Riprova» sugli archivi ZIP, archivio sbagliato aprendone due di seguito
- La ricerca nelle sottocartelle si ferma quando si apre un'altra cartella

**Più veloce**
- Elenchi delle cartelle, riconnessione, apertura del cestino, copia e unione di cartelle con molti file
- Galleria: date, categorie e album si ricalcolano solo quando cambia qualcosa, e non si rilegge tutta dopo ogni
  trasferimento
- Backup: parte senza elencare tutta la cartella del NAS e legge meno volte le foto
- Avvio con più NAS; foto e video illeggibili non vengono riscaricati a ogni scorrimento
- Avanzamento dei trasferimenti aggiornato al massimo quattro volte al secondo, e posizione del brano ferma con lo
  schermo spento: meno batteria

## 1.31.1 — 2026-12-09
- Tema scuro: alcune scritte restavano nere sul fondo scuro (titoli del lettore audio, schermata di blocco, finestra
  delle eliminazioni e altre parti disegnate fuori dalle schermate normali). Ora ogni scritta e icona senza un colore
  suo prende il colore del testo del tema, chiaro sul tema scuro e scuro sul tema chiaro

## 1.31.0 — 2026-12-09
- Nuovo lettore audio a schermo pieno, come il lettore video: copertina del brano (o una grande nota), titolo e
  cartella, linea del tempo, e la stessa fila di pulsanti (precedente, −10 s, Play/Pausa, +10 s, successivo); sotto,
  i brani in coda, da toccare per farli partire. Si apre toccando il piccolo lettore in basso; la freccia lo
  nasconde lasciando la musica, la X la ferma
- La musica continua a schermo spento e ad app chiusa solo mentre c'è qualcosa in riproduzione: dopo 10 minuti di
  pausa, alla fine dei brani o premendo la X il lettore si chiude da solo, con la sua notifica, e non resta nulla
  attivo in background

## 1.30.0 — 2026-12-01
- Nuova regola dello stile Arancio UI: il contenuto non tocca mai la barra in alto. In ogni schermata (File, Le mie
  cartelle, Galleria e album, Pulizia rapida, Impostazioni, Backup, Collega il NAS, cestino, archivi, «Salva sul NAS» e
  widget) il primo elemento sta ad almeno 16 dp sotto l'intestazione, anche mentre carica, e l'ultimo ha spazio sopra
  la barra in basso e il pulsante «+»

## 1.29.0 — 2026-12-01
- Nuovo stile «Arancio UI», come le direttive della tela «UI per le mie app» del 1° dicembre:
  - carattere di sistema (Roboto) per tutte le scritte, al posto di IBM Plex Sans e JetBrains Mono; date e dimensioni
    con le cifre tutte larghe uguali
  - intestazione su fondo bianco con una riga sottile sotto; la scheda scelta (Foto/Video/Album, l'ordinamento, la
    categoria) ha una lineetta arancio sotto l'icona al posto del cerchio colorato
  - l'elenco dei file sta in una scheda bianca con bordo e angoli arrotondati, con l'icona del tipo in un quadratino
    colorato
  - il pulsante «+» è quadrato con angoli arrotondati, sfumato nel colore principale, con la croce bianca e un'ombra
    colorata; premuto si rimpicciolisce un poco
  - barra in basso più alta, senza la pastiglia: la sezione attiva è nel colore principale scuro
  - colori nuovi: fondo più bianco (#FDFBFA), testi più scuri, scritte colorate più scure e leggibili; tema scuro con
    fondo quasi nero (#12100F)
  - i colori principali seguono le sei marche delle direttive; il testo sui pulsanti pieni è bianco (scuro solo su
    Giallo e Verde)
- Nella Galleria il numero di elementi del mese sta a destra
- App più leggera: tolti i file dei caratteri

## 1.28.7 — 2026-11-29
- «Libera spazio» toglie dal telefono anche le foto che l'app aveva già caricato e che poi hai cancellato
  direttamente dal NAS (o spostato altrove): prima restavano sul telefono perché non trovava più la copia sul NAS
- «Libera spazio» toglie anche le foto eliminate dalla Galleria, riconosciute dall'elenco delle eliminate anche dopo
  una reinstallazione dell'app

## 1.28.6 — 2026-11-21
- Pulizia del codice, senza cambiamenti in quello che vedi: ogni file ha la sua intestazione e ogni funzione
  pubblica la sua descrizione, nessuna funzione supera le 80 righe (le schermate più lunghe sono divise in parti),
  numeri senza nome sostituiti da costanti
- Tolto il codice doppio: un solo modo di creare cartelle, leggere e scrivere i file di testo sul NAS, scegliere il
  nome di una copia, calcolare le chiavi della cache e mostrare l'avanzamento delle eliminazioni (File, Galleria e
  cestino della Pulizia rapida); campo password e riquadro delle foto condivisi tra le schermate
- Più leggera: la Galleria riordina i mesi solo quando le foto cambiano, non a ogni cambio di scheda o categoria; le
  miniature calcolano la loro chiave una volta sola; i download leggono la dimensione del file senza una richiesta in
  più al NAS

## 1.28.5 — 2026-11-21
- Sicurezza: con lo sblocco con impronta attivo, anche «Salva sul NAS» (Condividi da un'altra app) e la scelta della
  cartella del widget chiedono lo sblocco, se l'app non è stata sbloccata da poco; e l'elenco delle app recenti non
  mostra più l'anteprima di foto e cartelle
- Sicurezza: «Salva sul NAS» accetta solo file che arrivano davvero da un'altra app
- Sicurezza: la scelta della cartella del widget risponde solo per un widget di SMBCommander
- Sicurezza: un archivio ZIP danneggiato o costruito apposta viene rifiutato subito, e un file che dentro l'archivio
  è più grande di quanto dichiara si ferma invece di riempire il NAS
- Sicurezza: aggiornate due librerie usate di riflesso per la condivisione delle cartelle (commons-io,
  commons-lang3) a versioni senza difetti noti
- Sicurezza: «Scollega NAS» cancella anche le copie lasciate dalle altre app che salvavano sul NAS
- Sicurezza: nella compilazione su GitHub la chiave di firma arriva solo ai passaggi che la usano

## 1.28.4 — 2026-11-21
- Modificato: Indietro sale sempre alla cartella che contiene quella aperta, secondo il percorso completo, un livello
  alla volta fino alla cartella condivisa (o al NAS) e poi a «Le mie cartelle», come nei gestori SMB. La 1.28.3
  rifaceva invece le cartelle nell'ordine in cui le avevi aperte. Resta che tornando a una cartella la ritrovi
  scorsa dove l'avevi lasciata
- Corretto: nel selettore di file di Android, le cartelle condivise dentro la cartella di un altro NAS ora sono
  riconosciute come sue
- Corretto: il Cestino mostra (e svuota dopo 30 giorni) anche gli elementi eliminati nelle cartelle condivise di un
  altro NAS aggiunto come cartella intera; prima restavano nascosti
- Corretto: «Scollega NAS» ferma anche la musica in riproduzione, i trasferimenti in coda e gli elementi da
  incollare, che altrimenti continuavano a cercare il NAS appena dimenticato
- Corretto: se Android rifiuta di tenere attivi i trasferimenti in sottofondo (app aperta dallo sfondo), l'app non si
  chiude più: i trasferimenti continuano mentre l'app è aperta
- Corretto (batteria): con l'app in sottofondo non si preparano più le miniature della Galleria né si dividono le
  foto in categorie, e un backup finito non fa più rileggere tutta la cartella del NAS: tutto riprende quando
  riapri l'app
- Corretto (batteria): durante copie e caricamenti la notifica e la scheda dell'avanzamento si aggiornano qualche
  volta al secondo invece che a ogni pezzo di file copiato, cioè centinaia di volte al secondo
- Corretto (batteria): il backup non parte più ogni volta che Android avvia l'app da solo (backup orario, widget,
  musica) ma solo quando la apri tu; e con il NAS non raggiungibile (un Wi-Fi fuori casa) aspetta il controllo
  dell'ora dopo invece di riprovare subito più volte rileggendo tutte le foto del telefono

## 1.28.3 — 2026-11-21
- Corretto: tornando indietro verso la cartella di un altro NAS (quella che elenca le sue cartelle condivise) l'app
  si chiudeva di colpo. Ora l'elenco si apre, e lì non si possono più selezionare le cartelle condivise, che non si
  possono copiare né eliminare. Lo stesso valeva per «Salva sul NAS» scegliendo la cartella di un altro NAS
- Modificato: Indietro rifà il percorso al contrario, una cartella alla volta, come le hai aperte (cambiato di nuovo
  nella 1.28.4)
- Modificato: tornando a una cartella la ritrovi scorsa dove l'avevi lasciata

## 1.28.2 — 2026-11-21
- Modificato: l'alone del pulsante «+» non è più fisso. A riposo il pulsante è piatto; l'alone compare animato
  quando lo tocchi e poi sfuma
- Corretto: la scritta sotto i pulsanti del lettore video («Adatta», «10 s») veniva tagliata dalla nuova forma tonda
  dei pulsanti; ora il tondo fa solo da sfondo e la scritta resta sempre intera

## 1.28.1 — 2026-11-21
- Modificato: angoli di pulsanti e campi a 10 invece di 14, come nell'ultima versione della Specifica «Arancio Mix»

## 1.28.0 — 2026-11-21
- Modificato: aspetto secondo la nuova Specifica «Arancio Mix». Il tema chiaro è quello normale e quello scuro si
  accende da Impostazioni › Aspetto › Tema, senza più seguire il telefono. Angoli più morbidi (pulsanti e campi 14,
  riquadri 20), pulsanti a icona tondi, il «+» tondo con l'alone del colore principale. Nel tema chiaro il colore
  principale è quello puro per pulsanti e icone, con la variante scura solo per le scritte. Colori di stato della
  specifica. Foto e video restano sempre su fondo scuro
- Corretto: le icone di Copia, Rinomina, Elimina, Annulla, Salta, Persone, Data, Dimensione, Colori e Accendi non
  erano al centro del proprio pulsante (spostate di mezzo punto o uno): ora ogni disegno è centrato
- Modificato: intestazione molto più bassa e uguale in tutte le schermate, con qualsiasi zoom. Una riga sottile con
  il percorso in grigio e il nome della pagina, e sotto una riga sola di pulsanti: a sinistra Indietro e quelli che
  scelgono cosa vedere, a destra le azioni. Se non ci stanno si stringono tutti allo stesso modo, senza andare a
  capo. Scorrendo resta solo la riga dei pulsanti, con Indietro sempre a portata
- Modificato: le schede Foto / Video / Album della Galleria e l'ordinamento per nome, data e dimensione delle
  cartelle sono pulsanti con un'icona sulla stessa riga delle azioni, non più scritte su una riga a parte; quello
  attivo ha il fondo colorato scuro
- Corretto: percorso e nome della cartella stanno sempre su una riga sola; se sono più lunghi dello schermo si vede
  la fine (le cartelle più vicine) e si scorre di lato per leggere l'inizio
- Corretto: una cartella condivisa che si chiama come il suo NAS non viene più scritta due volte nel percorso

## 1.27.1 — 2026-11-21
- Corretto: toccando File, Galleria o Impostazioni nella barra in basso l'animazione non scatta più mentre la
  sezione si apre. La Galleria legge dal telefono l'elenco delle foto senza bloccare lo schermo, la sezione File non
  decifra più la password del NAS a ogni apertura, e la pastiglia parte un attimo dopo il tocco, a sezione disegnata
- Modificato: niente più lampo chiaro quando tocchi un pulsante della barra in basso; resta solo la pastiglia che
  scivola

## 1.27.0 — 2026-11-21
- Nuovo: nella Galleria (anche nella scheda Video) e in File le anteprime dei video sono animate: mostrano a turno
  due o tre momenti del video (dopo 2 secondi, dopo 10, a metà) con una breve dissolvenza. Si animano solo quelle
  sullo schermo; i fotogrammi si leggono dal NAS una volta sola, quando l'anteprima resta ferma per un attimo, e
  restano nella cache delle miniature con un tetto loro di 100 MB. Mentre guardi un video la lettura aspetta
- Nuovo: interruttore «Anteprime animate dei video» in Impostazioni › Opzioni (acceso di partenza)
- Modificato: i video lunghi partono prima. Il lettore legge il NAS a blocchi che crescono da 256 KB fino a 2 MB e
  chiede il blocco seguente prima che serva; l'inizio e l'indice (la parte in fondo agli MP4) degli ultimi video
  aperti restano in memoria, così riaprirli o tornare all'inizio è immediato. Nessun video viene salvato sul
  telefono

## 1.26.0 — 2026-11-21
- Nuovo: più NAS, ognuno con il suo utente e la sua password. Ogni NAS in più compare in File come una cartella
  con il nome che gli dai; dentro ci sono le sue cartelle condivise e il resto funziona come sempre
- Nuovo: copia e sposta funzionano anche da un NAS all'altro, con la stessa verifica SHA-256 di ogni trasferimento;
  spostando, l'originale viene eliminato solo dopo che la copia è risultata identica
- Nuovo: Impostazioni › NAS › Altri NAS per aggiungere, modificare o togliere un NAS; le password restano cifrate
  sul telefono come quella del NAS principale, e ogni NAS viene riconosciuto prima di ricevere la password
- Nuovo: «Aggiungi una cartella» permette di scegliere su quale NAS, anche per le cartelle condivise nascoste, e
  ha il pulsante «Collega un altro NAS»
- Nuovo: Impostazioni › Opzioni › «Mostra NAS e utente sotto le cartelle» scrive in piccolo, sotto
  ogni cartella di File, l'indirizzo del NAS e l'utente con cui l'app vi accede (spenta di default)
- Backup foto e Galleria restano sul NAS principale

## 1.25.0 — 2026-11-21
- Nuovo: le Impostazioni sono divise in menu separati, uno per argomento: «Backup foto» (backup automatico, cartella
  sul NAS, libera spazio, album da salvare), «Opzioni» (interruttori del backup e della Galleria, funzioni
  facoltative), «Aspetto» (colore principale) e «NAS» (indirizzo e utente). Ogni menu apre la sua pagina
- Modificato: il terzo pulsante della barra in basso si chiama «Impostazioni» e ha l'icona dell'ingranaggio; la
  notifica del backup e i pulsanti «Vai al backup foto» aprono direttamente la pagina «Backup foto»
- Nuovo: nella Galleria, tra le schede Foto e Album, c'è la scheda «Video» che mostra solo i video, per data
- Modificato: con tre schede i quattro pulsanti della Galleria stanno accanto al titolo; scorrendo in giù titolo
  e schede spariscono e restano solo i pulsanti
- Modificato: i pulsanti con un'icona si adattano da soli allo spazio: da 56 dp sugli schermi larghi scendono fino
  a 40 dp su schermi stretti, con lo zoom dello schermo alto o con il testo grande, e l'icona resta metà del pulsante
- Corretto: in «Aspetto» i nomi dei colori non vengono più spezzati a metà parola: se tre caselle per riga non
  bastano diventano due, o una

## 1.24.0 — 2026-11-21
- Modificato: mentre scorri le foto della Galleria o i file di una cartella verso il basso l'intestazione si
  rimpicciolisce: il titolo sparisce e resta solo la riga dei pulsanti; torna intera appena scorri in su
- Modificato: intestazioni più basse. Il titolo va a capo accanto ai pulsanti invece di spingerli su una riga sotto;
  succede solo se nemmeno la parola più lunga del titolo ci sta
- Modificato: nella Galleria i quattro pulsanti (categorie, visualizzazione, Pulizia rapida, Aggiorna) restano
  separati e stanno sulla riga delle schede Foto/Album; il titolo ha una riga sua e non viene mai tagliato
- Modificato: barra di navigazione in basso più bassa, con icone più piccole e meno spazio vuoto; la pastiglia
  colorata scivola da una sezione all'altra allungandosi, e l'icona attiva si ingrandisce appena
- Corretto: anche il pulsante delle categorie della Galleria ha l'icona nel colore principale; con una categoria
  scelta il pulsante ha il fondo colorato scuro, per vedere subito che c'è un filtro

## 1.23.0 — 2026-11-21
- Corretto: nessuna scritta viene più tagliata con i puntini, con qualsiasi dimensione dello schermo, zoom o grandezza
  del carattere. I titoli in alto vanno a capo; se titolo e pulsanti non stanno sulla stessa riga, i pulsanti passano
  su una riga loro sotto il titolo, a destra, e vanno a capo anche loro se serve
- Corretto: nomi di file, percorsi, dettagli e messaggi negli elenchi, nei dialoghi e nel mini lettore vanno a capo
  invece di essere tagliati; schede e pulsanti con del testo crescono in altezza quando serve
- Modificato: le icone di tutti i pulsanti hanno il colore principale scelto nelle Impostazioni, sempre su fondo
  scuro (rosso resta solo per eliminare); il pulsante principale (Riproduci) ha il fondo scuro con il bordo colorato
- Modificato: i pulsanti con un'icona si rimpiccioliscono appena quando li premi e, se non disponibili, sono
  sbiaditi al 50%, come gli altri pulsanti del kit Arancio UI

## 1.22.0 — 2026-11-21
- Modificato: tutti i pulsanti con un'icona hanno lo stile e la misura di quelli del lettore video (56 dp, icona di
  28 dp): intestazioni di File, Galleria, Album, Cestino, Pulizia rapida e Archivi, righe degli elenchi e mini
  lettore musicale
- Modificato: nel visualizzatore le azioni sulla foto o sul video (Informazioni, Condividi, Apri l'originale, Salva sul
  telefono, Elimina) stanno in una barra in basso, come quella del video; in alto restano Indietro e il nome del file
- Modificato: con dei file o delle foto selezionati il titolo è solo il numero, per fare posto ai pulsanti più grandi
- Modificato: nel mini lettore musicale Riproduci/Pausa è pieno del colore principale come nel lettore video, e da
  aperto i pulsanti hanno una riga tutta loro
- Modificato: icone della barra di navigazione in basso più grandi

## 1.21.0 — 2026-11-20
- Aggiunto: opzione «Avvia subito i video» in Impostazioni › Funzioni facoltative (spenta finché non la accendi)
- Aggiunto: si scorre da un video all'altro anche durante la riproduzione, e il video successivo parte da solo
- Aggiunto: pulsanti indietro e avanti di 10 secondi nella barra dei comandi, oltre al doppio tocco
- Aggiunto: messaggio chiaro quando un video non si può riprodurre, con un tocco per riprovare
- Modificato: un tocco in qualsiasi punto del video fermo lo fa partire, non solo sul pulsante Riproduci
- Modificato: i comandi stanno in una barra sotto il video, con pulsanti più grandi: Riproduci/Pausa per primo a
  sinistra, poi indietro e avanti; a destra adattamento e schermo intero
- Modificato: sul video resta solo il pulsante Riproduci, e solo quando il video è fermo
- Modificato: il video parte prima (un solo lettore riusato per tutti i video, meno attesa iniziale sulla rete di
  casa) e la musica in riproduzione si ferma quando parte un video
- Modificato: il video va in pausa quando esci dall'app, e lo schermo può spegnersi quando è in pausa

## 1.20.0 — 2026-11-20
- Aggiunto: album nella Galleria. Ogni cartella dentro la cartella del backup è un album con le foto che contiene;
  si aprono dalla nuova scheda «Album», divisi tra album con un nome proprio e cartelle per data.
- Aggiunto: «Nuovo album» crea la cartella corrispondente sul NAS.
- Aggiunto: «Sposta in un album» dalla selezione sposta le foto di cartella sul NAS, nella coda dei trasferimenti,
  senza mai sovrascrivere un file con lo stesso nome.
- Modificato: con delle foto selezionate il titolo è più corto («3 selezionate»), per fare posto al nuovo pulsante.
