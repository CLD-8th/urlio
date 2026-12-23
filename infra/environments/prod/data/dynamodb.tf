# Item keys: PK=LINK#{link_id}, SK=DATE#YYYY-MM-DD; non-key attributes remain schemaless.
resource "aws_dynamodb_table" "click_stats" {
  name         = local.click_stats_table_name
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "PK"
  range_key    = "SK"

  attribute {
    name = "PK"
    type = "S"
  }

  attribute {
    name = "SK"
    type = "S"
  }

  point_in_time_recovery {
    enabled = true
  }

  tags = {
    Name = local.click_stats_table_name
  }
}
