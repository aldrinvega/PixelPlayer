# PixelPlayer (personal fork)

A personal Android player for music, audiobooks and podcasts from self-hosted servers. It shares those servers and the Helper with the retro flip phone.

## Library

**Section**:
One of the three top-level parts of the Library: Music, Audiobooks, Podcasts. An item belongs to exactly one Section and never appears in another.
_Avoid_: Category, mode, tab (a tab lives inside a Section)

**Music**:
The Section holding songs, from the device or a music server such as Navidrome.
_Avoid_: Songs (that is one tab of Music)

**Audiobook**:
A book from an Audiobookshelf book library, made of one or more audio files and divided into chapters.
_Avoid_: Book file, track

**Podcast**:
A subscribed show whose Episodes appear in the Podcasts Section.
_Avoid_: Show, feed, channel

**Subscription**:
A Podcast added to the Audiobookshelf podcast library. The server fetches its new Episodes, so a Subscription is shared by every device on that server.
_Avoid_: Follow, favourite

**Episode**:
One playable item of a Podcast.
_Avoid_: Track, song

## Listening

**Listening progress**:
The saved position and finished state of one Audiobook or Episode. The most recently updated copy wins, whether it is on the phone or on the server.
_Avoid_: Bookmark, resume point

**Download**:
A copy of an Audiobook or Episode saved on the phone so it plays without a connection.
_Avoid_: Offline copy, cache, save (and never for a Get)

**Get**:
A request for the Helper to fetch something new into a Media server: an Audiobook from AudioBook Bay into Audiobookshelf, or a song or album from Soulseek into Navidrome. A Get changes the server library; it puts nothing on the phone.
_Avoid_: Download, torrent, grab

**Librarian**:
The Helper's AI that turns a plain request into the best Soulseek file and says why it chose it. It only suggests; a Get still needs a tap.
_Avoid_: AI search, assistant

## Servers

**Media server**:
A self-hosted server that the app reads a Section's content from: Navidrome for Music, Audiobookshelf for Audiobooks.
_Avoid_: Backend, account, source

**Helper**:
The self-hosted service that both phones call for work that should not run on a phone, such as Gets from AudioBook Bay and Soulseek.
_Avoid_: Mac helper, retro-transcode, backend
