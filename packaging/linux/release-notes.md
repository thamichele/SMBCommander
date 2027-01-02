## Android

APK firmato. Gli aggiornamenti arrivano anche dal repository F-Droid
https://raw.githubusercontent.com/thamichele/SMBCommander/fdroid/repo

## Linux (PC a 64 bit)

Questi comandi si danno una volta sola: poi SMBCommander si aggiorna insieme al sistema, con `sudo apt upgrade` o
`sudo pacman -Syu`.

**Debian e Ubuntu**

```bash
sudo apt install -y curl
sudo mkdir -p /etc/apt/keyrings
curl -fsSL https://github.com/thamichele/SMBCommander/releases/latest/download/smbcommander.asc | sudo tee /etc/apt/keyrings/smbcommander.asc > /dev/null
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/smbcommander.asc] https://github.com/thamichele/SMBCommander/releases/latest/download /" | sudo tee /etc/apt/sources.list.d/smbcommander.list
sudo apt update
sudo apt install -y smbcommander
```

**Arch Linux**

```bash
curl -fsSL https://github.com/thamichele/SMBCommander/releases/latest/download/smbcommander.asc | sudo pacman-key --add /dev/stdin
sudo pacman-key --lsign-key 36D6C8D8F7694FB7C39880067BB4BF995A49B6A4
printf '\n[smbcommander]\nServer = https://github.com/thamichele/SMBCommander/releases/latest/download\n' | sudo tee -a /etc/pacman.conf
sudo pacman -Syu smbcommander
```
