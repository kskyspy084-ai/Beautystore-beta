' Chay "Giu Chrome may tram" an hoan toan (khong nhay cua so). Neu dang chay roi thi ban moi tu thoat.
Set s = CreateObject("WScript.Shell")
s.Run "powershell.exe -NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File """ & s.ExpandEnvironmentStrings("%LOCALAPPDATA%") & "\BeautyStore\giu-chrome-may-tram.ps1""", 0, False
