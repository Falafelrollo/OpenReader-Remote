package de.rollo.openreaderremote;
public final class ReleaseNotesHistoryTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        ReleaseNotesHistory h=new ReleaseNotesHistory("2.22\r\n# Changelog\r\n\r\n## 2.24\r\n- New notes\r\n## 2.23 (preview)\r\n- Other feature\r\n## 2.22\r\n- Current bridge\r\n## 2.21\r\n- Older notes\r\n");
        check(h.minimumBridge.equals("2.22"));
        check(h.all().contains("Older notes"));check(!h.all().contains("# Changelog"));
        String since=h.since("2.22","2.24");check(since.contains("New notes")&&since.contains("Other feature")&&!since.contains("Current bridge"));
        String unknown=h.since("","2.24");check(unknown.contains("New notes")&&!unknown.contains("Other feature"));
        check(h.since("2.22","2.23").contains("Other feature")&&!h.since("2.22","2.23").contains("New notes"));
        check(h.bridgeNeedsUpdate("2.21")&&!h.bridgeNeedsUpdate("2.22")&&!h.bridgeNeedsUpdate("2.100"));
        check(ReleaseNotesHistory.showUpgrade(25,26,10,20));
        check(ReleaseNotesHistory.showUpgrade(-1,26,10,20));
        check(!ReleaseNotesHistory.showUpgrade(-1,26,20,20));
        check(!ReleaseNotesHistory.showUpgrade(26,26,10,20));
        check(!ReleaseNotesHistory.showUpgrade(27,26,10,20));
        System.out.println("ReleaseNotesHistoryTest passed");
    }
}
