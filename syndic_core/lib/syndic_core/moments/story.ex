defmodule SyndicCore.Moments.Story do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "moments" do
    belongs_to :author, SyndicCore.Accounts.User
    field :content, :string, default: ""
    field :media_url, :string
    field :media_type, :string
    field :location, :map
    field :mentions, {:array, :binary_id}, default: []
    field :expires_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(story, attrs) do
    story
    |> cast(attrs, [
      :author_id,
      :content,
      :media_url,
      :media_type,
      :location,
      :mentions,
      :expires_at
    ])
    |> validate_required([:author_id, :content, :expires_at])
    |> validate_length(:content, max: 250)
    |> validate_inclusion(:media_type, ["image", "video", "audio"], allow_nil: true)
    |> validate_content_or_media()
  end

  defp validate_content_or_media(changeset) do
    if String.trim(get_field(changeset, :content) || "") == "" and
         is_nil(get_field(changeset, :media_url)) do
      add_error(changeset, :content, "must include text or media")
    else
      changeset
    end
  end
end
