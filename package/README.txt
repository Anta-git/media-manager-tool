MEDIA MANAGER
Browse, search and tag the pictures on your own computer, and find duplicates.
Nothing is uploaded to the internet.


START
  Windows   Open media-manager.exe. Windows may warn about an unknown
            publisher, because the app isn't signed. To go on, select
            "More info" and then "Run anyway".
  Linux     Run bin/media-manager.

A text window opens, and then the app opens in your browser. If it doesn't,
go to http://localhost:8080. The first start takes a little longer.

To stop the app, close the text window. On Linux, press Ctrl+C in it.


ADD PICTURES
  Select folders    The app reads the folders you choose. Your pictures stay
                    where they are. You can choose several at once.
  Drag and drop     Drop pictures or folders anywhere on the page. They are
                    copied to "Media Manager" inside your Pictures folder.
  Select pictures   The same as dropping them.

It reads JPG, PNG, GIF, WebP, BMP and TIFF. To pick up new pictures from a
folder later, select that folder again.


SEARCH
  beach                        has the tag, or the word in its file name
  cat or dog                   either one
  beach -night                 the first without the second
  (cat or dog) year:2023       brackets group things together
  width>=1920 type:png,jpg     at least this wide, and one of these types

Select Tips in the app for more. Open a picture to add tags or mark it as a
favorite.


DUPLICATES
The Duplicates page finds the same picture in different sizes and formats.
You choose which copies go. Nothing is removed until you confirm, and removed
files go to the Recycle Bin (the trash on Linux).


WHAT IS IN THIS FOLDER
Keep everything together. The app doesn't start without the other folders.
  Windows   media-manager.exe starts the app. "app" holds the program and its
            database, and "runtime" holds the Java it runs on.
  Linux     bin/media-manager starts the app. "lib" holds the rest.


HOW IT WORKS
The app is a small web server that only this computer can reach. It is
written in Java, and the page in your browser talks to it. It reads each
picture's size, date and tags, and keeps them in a PostgreSQL database with
small previews. That is why searching stays fast with many pictures.

The database and previews are in the ".media-manager" folder inside your user
folder. To remove the app, delete that folder and this one. Your pictures are
not in either of them.


Source code: https://github.com/Anta-git/media-manager-tool
