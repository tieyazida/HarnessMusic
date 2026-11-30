package com.tieyazida.claudemusic;

import static org.junit.Assert.assertEquals;

import com.tieyazida.claudemusic.api.KuwoDes;

import org.junit.Test;

/**
 * 酷我 DES 变体的金标向量（与 LenoMusic kuwo_des.leno 文件末尾注释逐字节一致）。
 */
public class KuwoDesTest {

    @Test
    public void goldVectors() {
        assertEquals("lRB6F4cFq24=", KuwoDes.encryptQuery("A"));
        assertEquals("c728gu5BkTk=", KuwoDes.encryptQuery("ABCDEFG"));
        assertEquals("oPA67H8m9vRqY0iIU+Qd0Q==", KuwoDes.encryptQuery("ABCDEFGH"));
        assertEquals("oPA67H8m9vSBuxSWuOFBNQ==", KuwoDes.encryptQuery("ABCDEFGHI"));
        assertEquals("dH2+2xud1kpIPHpNmEyB+2pjSIhT5B3R",
                KuwoDes.encryptQuery("0123456789abcdef"));
    }
}
