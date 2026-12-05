package com.baidu.tieba.myCollection.baseEditMark;

import com.baidu.tbadk.baseEditMark.MarkData;

public final class MarkModel {
    public MarkData data;
    public Task currentTask;

    public MarkModel(String threadId) {
        data = new MarkData(threadId);
    }

    public static final class Result {
        private final boolean success;

        public Result(boolean success) {
            this.success = success;
        }

        public boolean isSuccess() {
            return success;
        }
    }

    public static final class Task {
        public final MarkModel model;
        public final boolean collect;

        public Task(MarkModel model, boolean collect) {
            this.model = model;
            this.collect = collect;
            model.currentTask = this;
        }

        public void complete(Result result) {
            model.currentTask = null;
        }
    }
}
