defmodule SyndicCore.Privacy do
  @moduledoc """
  Visibilitas field profil berdasarkan setelan privacy pengguna:

    * `bio`       -> bio_status
    * `presence`  -> status online/offline
    * `last_seen` -> waktu terakhir dilihat

  Nilai privacy per field: `everyone` / `contacts` / `contacts_except` / `nobody`.
  Mode `contacts_except` memakai tabel `privacy_exceptions` sebagai daftar kontak
  yang justru disembunyikan.
  """

  import Ecto.Query

  alias SyndicCore.Repo
  alias SyndicCore.Accounts.{User, PrivacyException}
  alias SyndicCore.Circles.CircleMember
  alias SyndicCore.Pin
  alias SyndicCore.Pin.Contact

  @fields ~w(bio presence last_seen)
  @contacts_mode "contacts"

  def fields, do: @fields

  @doc "Apakah `viewer` boleh melihat `field` milik `target`."
  def visible?(%User{} = target, %User{} = viewer, field) when field in @fields do
    target.id == viewer.id or
      do_visible?(privacy_value(target, field), target.id, viewer.id, field)
  end

  def visible?(_, _, _), do: true

  defp do_visible?("everyone", _target_id, _viewer_id, _field), do: true
  defp do_visible?("nobody", _target_id, _viewer_id, _field), do: false

  defp do_visible?(@contacts_mode, target_id, viewer_id, _field) do
    contact?(target_id, viewer_id)
  end

  defp do_visible?("contacts_except", target_id, viewer_id, field) do
    contact?(target_id, viewer_id) and not excluded?(target_id, field, viewer_id)
  end

  defp do_visible?(_other, _target_id, _viewer_id, _field), do: true

  defp privacy_value(%User{bio_privacy: v}, "bio"), do: v
  defp privacy_value(%User{presence_privacy: v}, "presence"), do: v
  defp privacy_value(%User{last_seen_privacy: v}, "last_seen"), do: v

  defp contact?(target_id, viewer_id) do
    Repo.exists?(
      from c in Contact,
        where:
          c.status == "accepted" and
            ((c.requester_id == ^target_id and c.recipient_id == ^viewer_id) or
               (c.requester_id == ^viewer_id and c.recipient_id == ^target_id))
    )
  end

  defp excluded?(target_id, field, viewer_id) do
    Repo.exists?(
      from e in PrivacyException,
        where: e.user_id == ^target_id and e.field == ^field and e.excluded_user_id == ^viewer_id
    )
  end

  @doc """
  Data publik `target` yang sudah disaring dari sudut pandang `viewer`.
  Field yang tidak boleh dilihat diisi `nil` (presence memakai "offline").
  """
  def public_user(%User{} = target, %User{} = viewer) do
    %{
      id: target.id,
      pin: target.pin,
      display_name: target.display_name,
      avatar_url: target.avatar_url,
      # Presence efektif memperhitungkan koneksi socket hidup: tanpa koneksi,
      # pengguna selalu tampak offline (status manual busy/away/brb hanya
      # berlaku selama online).
      presence:
        if(visible?(target, viewer, "presence"),
          do: SyndicCore.PresenceTracker.effective_presence(target),
          else: "offline"
        ),
      bio_status: if(visible?(target, viewer, "bio"), do: target.bio_status, else: nil),
      last_seen_at:
        if(visible?(target, viewer, "last_seen"),
          do: target.last_seen_at || target.updated_at,
          else: nil
        )
    }
  end

  @doc "Peta daftar pengecualian per field milik pengguna."
  def exceptions_map(%User{id: user_id}) do
    rows =
      from(e in PrivacyException, where: e.user_id == ^user_id)
      |> Repo.all()

    base = %{"bio" => [], "presence" => [], "last_seen" => []}

    Enum.reduce(rows, base, fn e, acc ->
      Map.update(acc, e.field, [e.excluded_user_id], &[e.excluded_user_id | &1])
    end)
  end

  @doc """
  Daftar ID pengguna yang diizinkan melihat status presence `target` berdasarkan
  setelan `presence_privacy`. Dipakai untuk mengarahkan broadcast realtime hanya
  ke penerima yang berhak, bukan ke seluruh lobby publik.
  """
  def presence_audience(%User{} = target) do
    case target.presence_privacy do
      "everyone" ->
        all_user_ids() -- [target.id]

      "nobody" ->
        []

      "contacts" ->
        Pin.accepted_contact_ids(target.id)

      "contacts_except" ->
        Pin.accepted_contact_ids(target.id) -- excluded_ids(target.id, "presence")

      _ ->
        Pin.accepted_contact_ids(target.id)
    end
  end

  defp all_user_ids, do: Repo.all(from u in User, select: u.id)

  defp excluded_ids(user_id, field) do
    Repo.all(
      from e in PrivacyException,
        where: e.user_id == ^user_id and e.field == ^field,
        select: e.excluded_user_id
    )
  end

  @doc """
  Daftar ID pengguna yang layak menerima update profil (nama/avatar/presence)
  milik `target`: kontak accepted + sesama anggota circle (grup) + lawan bicara
  chat direct. Payload yang dikirim tetap disaring per pemirsa lewat `public_user/2`.
  """
  def profile_audience(%User{id: user_id}) do
    co_members =
      Repo.all(
        from m in CircleMember,
          join:
            mine in subquery(
              from cm in CircleMember,
                where: cm.user_id == ^user_id,
                select: %{circle_id: cm.circle_id}
            ),
          on: mine.circle_id == m.circle_id,
          where: m.user_id != ^user_id,
          select: m.user_id
      )

    direct_peers =
      Repo.all(
        from d in SyndicCore.Directs.DirectChat,
          where: d.user_a_id == ^user_id or d.user_b_id == ^user_id,
          select:
            fragment(
              "CASE WHEN ? = ? THEN ? ELSE ? END",
              d.user_a_id,
              ^user_id,
              d.user_b_id,
              d.user_a_id
            )
      )

    (Pin.accepted_contact_ids(user_id) ++ co_members ++ direct_peers)
    |> Enum.uniq()
  end

  @doc "Mengganti seluruh daftar pengecualian untuk satu field."
  def replace_exceptions(%User{id: user_id}, field, excluded_ids) when field in @fields do
    ids = excluded_ids |> List.wrap() |> Enum.reject(&(&1 in [nil, ""])) |> Enum.uniq()
    now = DateTime.utc_now()

    Repo.transaction(fn ->
      Repo.delete_all(
        from e in PrivacyException, where: e.user_id == ^user_id and e.field == ^field
      )

      Enum.each(ids, fn excluded_id ->
        Repo.insert!(%PrivacyException{
          user_id: user_id,
          field: field,
          excluded_user_id: excluded_id,
          inserted_at: now,
          updated_at: now
        })
      end)
    end)

    {:ok, ids}
  end

  def replace_exceptions(_user, _field, _ids), do: {:error, :invalid_field}
end
