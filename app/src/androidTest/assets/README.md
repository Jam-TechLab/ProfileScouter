# Audio test fixture

`silence-4s.m4a` is four seconds of synthetic mono silence, not a microphone recording.
Generated with FFmpeg: `-f lavfi -i anullsrc=r=44100:cl=mono -t 4 -c:a aac -b:a 64000 -movflags +faststart`.
Used only to verify M4A trimming on Android without recording or sending real conversations.
