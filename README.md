# Media Manager

Browse, search and tag a large picture collection on your own computer. A Java and PostgreSQL app with a React page.
Your pictures are never moved or removed unless you confirm it.

- **Search language**: `(cat or dog) -type:png width>=1920 year:2023`, with errors that point at the mistake.
- **Duplicate finder**: matches the same picture across sizes, formats and quality, and treats small edits as different.
  You review the results, and removed files go to the Recycle Bin.
- **Background scans** that survive a crash. Kill the app halfway, start it again, and the scan carries on.
- **Dates** come from the photo's metadata, then from its file name, then from the file's modified date.
- **Tags** are read from the pictures' own keywords, and you can add yours.
- **Nothing to install**. The download brings its own Java and PostgreSQL.

## Run it

Get the download for your system from the [latest release](https://github.com/Anta-git/media-manager-tool/releases/latest).
Java and PostgreSQL are included.

- **Windows**: unzip `media-manager-windows.zip` and open `media-manager.exe`. Windows may warn about an unknown publisher,
  because the app isn't signed. Close the black window to stop the app.
- **Linux**: unpack `media-manager-linux.tar.gz` and run `media-manager/bin/media-manager`.
- **Anything else**, such as a Mac: install Java 21 or newer and run `java -jar media-manager.jar`.

It opens http://localhost:8080 in your browser. There are two ways to add pictures, and both take many at once:

- **Select folders** opens the system's folder window. The pictures stay where they are.
- **Drop** pictures or folders anywhere on the page. A browser doesn't say where a dropped file is, so these are copied to
  `Media Manager` in your Pictures folder.

The download has a [README.txt](package/README.txt) with the same instructions.

The index and thumbnails are kept in `.media-manager` in your home folder. Settings go on the command line, after the app's name:

| Setting | What it does |
|---|---|
| `--photos.data-dir=D:\index` | Keeps the index somewhere else |
| `--photos.added-dir=D:\pictures` | Copies dropped pictures somewhere else |
| `--photos.database-url=jdbc:postgresql://…` | Uses your own PostgreSQL instead of the bundled one |
| `--server.port=9000` | Uses another port |
| `--photos.open-browser=false` | Does not open the browser |

On Linux, the bundled PostgreSQL will not run as root. On Windows it may need the
[Visual C++ 2013 runtime](https://learn.microsoft.com/cpp/windows/latest-supported-vc-redist).

## The demo

The demo on the website is this same page with the [sample pictures](demo/pictures), but no server. A script runs the app on
the pictures, saves what it answers, and builds the page to use the saved answers. The searches it can show are every tag and
the ones in [demo-searches.json](web/src/demo-searches.json).

    mvn package && node demo/record.mjs                          # writes target/demo

The pictures are CC BY 2.0, and their photographers are listed in [credits.html](demo/credits.html).

## How it works

| Package | What it does |
|---|---|
| `add` | Opens the system's folder window, through Windows' COM interface or the desktop's own tool, and stores dropped pictures. |
| `search` | Turns the text into a tree with a recursive descent parser, then into SQL. User text only ever becomes parameters. |
| `jobs` | A job queue in PostgreSQL. Workers claim jobs with `FOR UPDATE SKIP LOCKED` and hold them through a lease. |
| `duplicates` | Finds candidates with tiny signatures, then compares each pair strictly. |
| `library` | Scans folders, reads metadata, makes thumbnails and stores the index. |
| `web` | The JSON API, which refuses requests from other websites. |

**What happens when the app is killed during a scan?** Files are saved in batches of 100. Each batch and the job's
progress are saved in one transaction, so they can't disagree. The dead worker stops renewing its lease, and the job is claimed
again within 30 seconds. The new run skips files that are already up to date. If the old worker was only slow, not dead, it finds that
it no longer holds the job and its batch is rolled back.

**How does it tell a copy from an edit?** It lines both pictures up and looks for the largest difference in any small patch,
so one changed spot is enough to reject a pair. A heavily compressed copy also differs, so the app repeats the JPEG
rounding from that file's own header on the better copy. If that explains the difference, they are the same picture.

**What protects files from being removed by mistake?** Every group keeps at least one file. Just before each removal, the
app checks that both files are exactly as they were when compared, and that they are not one file reached through two folders.

**How is the search tested?** Besides fixed cases, a test builds 300 random searches next to the same condition in plain
Java, and checks that PostgreSQL picks the same pictures.

## Develop

Needs Java 21, Maven and Node 22. Tests run against a real PostgreSQL, which they start themselves.

    mvn verify                                                   # build and test everything
    java -jar target/media-manager-tool-0.2.0.jar                # run it
    cd web && npm run dev                                        # the page alone, reloading as you edit

To release a version, raise the version in `pom.xml` on `main`. That builds the downloads, checks that they start, and publishes them.
