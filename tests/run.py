# SPDX-License-Identifier: GPL-3.0-only
from pathlib import Path
import subprocess
import tempfile
p = Path(__file__).resolve().parent
src = p.parent / 'app/src/main/java/cn/arycat/pods'
with tempfile.TemporaryDirectory() as t:
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-encoding','UTF-8','-d',t,
                    *(str(src/f) for f in ['WearDebounce.java','PlaybackGate.java','CaseFrame.java','ModeIntent.java','PeerWire.java','Frame.java','DetailText.java','WearEdges.java','Handoff.java','ListenMode.java','ResumeGuard.java','Packets.java','PodKeys.java']),
                    str(p/'LogicTests.java')],check=True)
    subprocess.run(['java','-cp',t,'cn.arycat.pods.LogicTests'],check=True)
