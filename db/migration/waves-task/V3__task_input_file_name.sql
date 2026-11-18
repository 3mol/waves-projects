-- 审计溯源：记录导入文件的原始文件名（multipart 取 originalFilename，
-- import-rows 场景为服务端生成的名字），任务列表展示与下载端点回填 Content-Disposition 用。
ALTER TABLE task ADD COLUMN input_file_name VARCHAR(255);
