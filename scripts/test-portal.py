"""Run isolated logic tests with a deterministic substitute for the Paper inventory codec."""
import re, tempfile, subprocess, json, zipfile
from pathlib import Path
root = Path(__file__).resolve().parents[1]
source = (root/'bootstrap/src/net/noasaba/skyblock/SkyLobby.java').read_text()
pack = source[source.index('    private record Pack'):source.index('    private boolean move(')]
pack = pack[:pack.index('        static Pack capture')] + pack[pack.index('        byte[] encode'):]
pack = pack[:pack.index('        void restore')] + '}'
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp)/'Test.java'
    path.write_text('''
import java.io.*;
import java.util.*;
class Test {
    record ItemStack(int value) {
        static byte[] serializeItemsAsBytes(ItemStack[] slots) {
            byte[] data = new byte[slots.length];
            for(int i=0;i<data.length;i++) if(slots[i]!=null)data[i]=(byte)slots[i].value;
            return data;
        }
        static ItemStack[] deserializeItemsFromBytes(byte[] data) {
            ItemStack[] out=new ItemStack[data.length];
            for(int i=0;i<data.length;i++) if(data[i]!=0)out[i]=new ItemStack(data[i]);
            return out;
        }
    }
''' + pack + '''
    public static void main(String[] args)throws Exception {
        Pack shape=new Pack(new ItemStack[41],new ItemStack[27],0,0,0);
        byte[][] saves=new byte[11][];
        for(int i=1;i<=10;i++){
            Pack p=Pack.decode(null,shape);
            assert p.level()==0 && p.items()[40]==null && p.ender()[26]==null;
            p.items()[40]=new ItemStack(i); p.ender()[26]=new ItemStack(2*i);
            saves[i]=new Pack(p.items(),p.ender(),i,0.25f,i*100).encode();
        }
        for(int i=10;i>=1;i--){
            Pack p=Pack.decode(saves[i],shape);
            assert p.level()==i && p.exp()==0.25f && p.total()==100*i;
            assert p.items()[40].value()==i && p.ender()[26].value()==2*i;
            try{Pack.decode(Arrays.copyOf(saves[i],10),shape);throw new AssertionError();}catch(IOException expected){}
        }
        System.out.println("PASS 10 inventory/ender chest/XP round trips and damaged record rejection (mock item codec)");
    }
}''')
    subprocess.run(['java','-ea',str(path)],check=True)
slots=list(map(int,re.search(r'buttons = \{(.*?)\}',source)[1].split(',')))[1:]
assert len(slots)==len(set(slots))==10 and all(0<=slot<36 for slot in slots)
assert 'joinShared(player)' not in source and 'move(player,0,spawn)' in source
assert 'provision(2)' in source and 'number>10' in source
with zipfile.ZipFile(root/'build/NoasabaSkyLobby.jar') as z:
    assert any(name.endswith('$Portal.class') for name in z.namelist())
print('PASS 10 unique GUI slots and compiled portal')
