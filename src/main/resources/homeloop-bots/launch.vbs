Set sh = CreateObject("WScript.Shell")
sh.CurrentDirectory = WScript.Arguments(0)
sh.Run WScript.Arguments(1), 0, False
