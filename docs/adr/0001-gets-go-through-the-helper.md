# Gets go through the Helper, not the app

A Get (a new Audiobook from AudioBook Bay) is a call to the self-hosted Helper's existing AudioBook Bay endpoints. The Helper scrapes AudioBook Bay and sends the magnet link to qBittorrent, which saves the book into the folder Audiobookshelf watches. The app never scrapes AudioBook Bay or talks to a torrent client itself. That flow was already built and tested for the retro flip phone. This way scraping and torrents stay off the phone, and both phones see the same Gets and the same progress.

Music Gets follow the same rule: the app calls the Helper's Soulseek endpoints, slskd downloads into Navidrome's music folder, a tagging script adds tags and covers and asks Navidrome to rescan, and the app syncs Navidrome shortly after a Get finishes.

## Considered Options

- Rebuild the scraping in the app and drive qBittorrent's Web UI directly. Rejected: it would duplicate tested code, need the qBittorrent password on the phone, and split Gets between two implementations.
