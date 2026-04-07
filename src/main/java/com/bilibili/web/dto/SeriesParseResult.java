package com.bilibili.web.dto;

import java.util.List;

public class SeriesParseResult {
    private String bvid;
    private String title;
    private List<Page> pages;

    public SeriesParseResult() {}

    public SeriesParseResult(String bvid, String title, List<Page> pages) {
        this.bvid = bvid;
        this.title = title;
        this.pages = pages;
    }

    public String getBvid() {
        return bvid;
    }

    public void setBvid(String bvid) {
        this.bvid = bvid;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<Page> getPages() {
        return pages;
    }

    public void setPages(List<Page> pages) {
        this.pages = pages;
    }

    public static class Page {
        private int index;
        private long cid;
        private String part;

        public Page() {}

        public Page(int index, long cid, String part) {
            this.index = index;
            this.cid = cid;
            this.part = part;
        }

        public int getIndex() {
            return index;
        }

        public void setIndex(int index) {
            this.index = index;
        }

        public long getCid() {
            return cid;
        }

        public void setCid(long cid) {
            this.cid = cid;
        }

        public String getPart() {
            return part;
        }

        public void setPart(String part) {
            this.part = part;
        }
    }
}
